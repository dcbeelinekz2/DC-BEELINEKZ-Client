package com.example.protocol

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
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
 * Manages the local download queue and real NMDC Client-to-Client (C2C) TCP transfers.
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

    /**
     * Handles an incoming `$ConnectToMe <myNick> <ip>:<port>` from a hub session.
     * Matches the oldest queued transfer from any peer on that hub and starts C2C transfer.
     */
    fun handleIncomingConnectToMe(hubKey: String, myNick: String, ip: String, port: Int) {
        if (port !in 1..65535 || ip.isBlank()) return
        val candidate = _items.value.lastOrNull {
            it.hubKey == hubKey && it.status == TransferStatus.QUEUED
        } ?: return

        startC2cDownload(candidate.id, myNick, ip, port)
    }

    fun startC2cDownload(itemId: Long, myNick: String, ip: String, port: Int) {
        val item = _items.value.find { it.id == itemId } ?: return
        if (activeJobs.containsKey(itemId)) return

        updateItem(itemId) {
            it.copy(status = TransferStatus.CONNECTING, errorMessage = null, speedBytesPerSec = 0L)
        }

        val job = scope.launch {
            var socket: Socket? = null
            try {
                socket = Socket()
                socket.connect(InetSocketAddress(ip, port), CONNECT_TIMEOUT_MS)
                socket.soTimeout = READ_TIMEOUT_MS
                val input = socket.getInputStream()
                val output = socket.getOutputStream()

                val safeMyNick = NmdcProtocol.sanitizeNick(myNick)
                writeCmd(output, "\$MyNick $safeMyNick|")
                writeCmd(output, "\$Lock EXTENDEDPROTOCOLABCABCABCABCABCABC Pk=BeeDC1.0|")

                var peerSupportsAdcGet = false
                var readyForGet = false
                val startWait = System.currentTimeMillis()

                while (!readyForGet && System.currentTimeMillis() - startWait < 12_000L) {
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
                            val randDir = Random.nextInt(1000, 32000)
                            writeCmd(output, "\$Direction Download $randDir|")
                            writeCmd(output, "\$Key ${NmdcProtocol.lockToKey(lockPayload)}|")
                        }
                        line.startsWith("\$Direction ") -> {
                            readyForGet = true
                        }
                        line.startsWith("\$Key ") -> {
                            readyForGet = true
                        }
                        line.startsWith("\$MaxedOut") -> {
                            throw IllegalStateException("У пользователя нет свободных слотов")
                        }
                        line.startsWith("\$Error ") -> {
                            throw IllegalStateException(line.removePrefix("\$Error "))
                        }
                    }
                }

                if (!readyForGet) {
                    throw IllegalStateException("Тайм-аут рукопожатия с пиром")
                }

                val targetSpec = when {
                    item.remotePath == "files.xml.bz2" -> "file files.xml.bz2"
                    item.tth != null && peerSupportsAdcGet -> "file TTH/${item.tth}"
                    else -> "file ${item.remotePath.replace('\\', '/')}"
                }
                writeCmd(output, "\$ADCGET $targetSpec 0 -1|")

                val response = readPipeCommand(input)
                    ?: throw IllegalStateException("Пир закрыл соединение до начала передачи")
                if (response.startsWith("\$Error ")) {
                    throw IllegalStateException(response.removePrefix("\$Error "))
                }
                if (!response.startsWith("\$ADCSND ")) {
                    throw IllegalStateException("Неожиданный ответ пира: $response")
                }

                val sndParts = response.split(' ')
                val byteCount = sndParts.lastOrNull()?.toLongOrNull() ?: item.totalBytes
                val destFile = resolveSafeDestination(item.fileName)

                updateItem(itemId) {
                    it.copy(
                        status = TransferStatus.DOWNLOADING,
                        totalBytes = if (byteCount > 0L) byteCount else it.totalBytes,
                        localPath = destFile.absolutePath
                    )
                }

                FileOutputStream(destFile).use { fos ->
                    val buf = ByteArray(16 * 1024)
                    var totalRead = 0L
                    var windowBytes = 0L
                    var lastTick = System.currentTimeMillis()
                    while (byteCount <= 0L || totalRead < byteCount) {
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
                        if (dt >= 400L) {
                            val speed = (windowBytes * 1000L) / dt.coerceAtLeast(1L)
                            updateItem(itemId) {
                                it.copy(downloadedBytes = totalRead, speedBytesPerSec = speed)
                            }
                            windowBytes = 0L
                            lastTick = now
                        }
                    }
                    updateItem(itemId) {
                        it.copy(
                            downloadedBytes = totalRead,
                            totalBytes = maxOf(it.totalBytes, totalRead),
                            speedBytesPerSec = 0L,
                            status = TransferStatus.COMPLETED,
                            localPath = destFile.absolutePath
                        )
                    }
                }
            } catch (ce: CancellationException) {
                updateItem(itemId) { it.copy(status = TransferStatus.CANCELLED, speedBytesPerSec = 0L) }
                throw ce
            } catch (e: Exception) {
                updateItem(itemId) {
                    it.copy(
                        status = TransferStatus.FAILED,
                        speedBytesPerSec = 0L,
                        errorMessage = e.message?.ifBlank { e.javaClass.simpleName } ?: "Ошибка передачи"
                    )
                }
            } finally {
                runCatching { socket?.close() }
                activeJobs.remove(itemId)
            }
        }
        activeJobs[itemId] = job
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

    private fun writeCmd(out: OutputStream, cmd: String) {
        out.write(cmd.toByteArray(Charsets.UTF_8))
        out.flush()
    }

    private fun readPipeCommand(input: InputStream): String? {
        val baos = ByteArrayOutputStream(256)
        while (baos.size() < 8192) {
            val b = input.read()
            if (b == -1) return null
            if (b == '|'.code) {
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
    }
}
