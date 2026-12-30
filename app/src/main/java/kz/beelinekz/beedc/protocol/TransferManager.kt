package kz.beelinekz.beedc.protocol

import kz.beelinekz.beedc.util.AppDebugLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

enum class TransferStatus(val label: String) {
    QUEUED("Ожидание пира"),
    CONNECTING("Подключение"),
    DOWNLOADING("Загрузка"),
    VERIFYING("Проверка TTH"),
    COMPLETED("Готово"),
    FAILED("Ошибка"),
    CANCELLED("Отменено");

    val isActive: Boolean get() = this == CONNECTING || this == DOWNLOADING || this == VERIFYING
    val isPending: Boolean get() = this == QUEUED || isActive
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
    val attempts: Int = 0,
    val nextAttemptAtMillis: Long = 0L
) {
    val progress: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
        else if (status == TransferStatus.COMPLETED) 1f else 0f
}

/**
 * Persistent download queue: resume of partial files, TTH verification and
 * automatic retries. [PeerSession] claims items from here.
 */
class TransferManager(
    private val downloadsDir: File,
    private val clock: () -> Long = System::currentTimeMillis
) : DownloadSource {
    private val partsDir = File(downloadsDir, ".parts")
    private val queueFile = File(downloadsDir, ".queue")
    private val closers = ConcurrentHashMap<Long, () -> Unit>()

    private val _items: MutableStateFlow<List<TransferItem>>
    val items: StateFlow<List<TransferItem>>

    /** Asks the hub to connect us with a peer. Returns false while the hub or peer is unavailable. */
    @Volatile
    var requestConnection: (hubKey: String, peerNick: String) -> Boolean = { _, _ -> false }

    private var nextId: Long

    init {
        partsDir.mkdirs()
        val restored = load()
        _items = MutableStateFlow(restored)
        items = _items.asStateFlow()
        nextId = (restored.maxOfOrNull { it.id } ?: 0L) + 1L
    }

    @Synchronized
    fun enqueueFile(
        hubKey: String,
        peerNick: String,
        fileName: String,
        remotePath: String,
        tth: String?,
        totalBytes: Long
    ): TransferItem {
        _items.value.firstOrNull {
            it.status.isPending && it.hubKey == hubKey && it.remotePath == remotePath &&
                it.peerNick.equals(peerNick, ignoreCase = true)
        }?.let { return it }

        val item = TransferItem(
            id = nextId++,
            hubKey = hubKey,
            peerNick = peerNick,
            fileName = sanitizeFileName(fileName),
            remotePath = remotePath,
            tth = tth?.ifBlank { null },
            totalBytes = totalBytes.coerceAtLeast(0L)
        )
        _items.update { listOf(item) + it }
        Trace.log("QUEUE ${item.peerNick}: ${item.remotePath} tth=${item.tth} size=${item.totalBytes}")
        save()
        return item
    }

    fun enqueueFileList(hubKey: String, peerNick: String): TransferItem = enqueueFile(
        hubKey = hubKey,
        peerNick = peerNick,
        fileName = "${peerNick}_${PeerSession.FILE_LIST}",
        remotePath = PeerSession.FILE_LIST,
        tth = null,
        totalBytes = 0L
    )

    /**
     * Requests connections for every peer with due items. Call periodically and
     * after changes to the queue.
     */
    fun pump() {
        val now = clock()
        val busy = _items.value.filter { it.status.isActive }.map { it.hubKey to it.peerNick.lowercase() }.toSet()
        _items.value
            .filter { it.status == TransferStatus.QUEUED && it.nextAttemptAtMillis <= now }
            .groupBy { it.hubKey to it.peerNick.lowercase() }
            .filterKeys { it !in busy }
            .values
            .forEach { waiting ->
                val peer = waiting.first()
                if (!requestConnection(peer.hubKey, peer.peerNick)) {
                    waiting.filter { it.errorMessage != WAITING_FOR_PEER }.forEach { item ->
                        Trace.log("QUEUE ${item.peerNick}: не на хабе или хаб отключён")
                        update(item.id) { it.copy(errorMessage = WAITING_FOR_PEER) }
                    }
                    return@forEach
                }
                Trace.log("QUEUE ${peer.peerNick}: запрошено соединение")
                waiting.forEach { item ->
                    if (item.attempts >= MAX_ATTEMPTS) {
                        finish(item.id, TransferStatus.FAILED, "Пир не отвечает")
                    } else {
                        update(item.id) {
                            it.copy(attempts = it.attempts + 1, nextAttemptAtMillis = now + backoff(it.attempts + 1))
                        }
                    }
                }
                save()
            }
    }

    @Synchronized
    override fun claim(hubKey: String, peerNick: String): Download? {
        if (peerNick.isBlank()) return null
        val ofPeer = _items.value.filter {
            it.peerNick.equals(peerNick, ignoreCase = true) && it.hubKey == hubKey
        }
        if (ofPeer.any { it.status.isActive }) return null
        // Newest items are at the head of the list, so the last one is the oldest.
        val item = ofPeer.lastOrNull { it.status == TransferStatus.QUEUED } ?: return null
        val part = partFile(item)
        // File lists change between requests and must not be resumed.
        if (item.tth == null && item.totalBytes <= 0L) part.delete()
        if (item.totalBytes > 0L && part.length() > item.totalBytes) part.delete()
        val offset = part.length()
        update(item.id) {
            it.copy(status = TransferStatus.CONNECTING, errorMessage = null, downloadedBytes = offset)
        }
        return Claim(item, offset)
    }

    private inner class Claim(private val item: TransferItem, override val offset: Long) : Download {
        override val remotePath = item.remotePath
        override val tth = item.tth

        override fun attach(close: () -> Unit) {
            closers[item.id] = close
        }

        override fun receive(input: InputStream, length: Long) {
            val part = partFile(item)
            val total = offset + length
            if (item.totalBytes > 0L && total != item.totalBytes) {
                throw PeerException("Размер файла у пира изменился", retryable = false)
            }
            ensureStillWanted()
            update(item.id) { it.copy(status = TransferStatus.DOWNLOADING, totalBytes = total) }

            var received = offset
            FileOutputStream(part, offset > 0L).use { out ->
                val buffer = ByteArray(BUFFER_BYTES)
                var windowStart = clock()
                var windowBytes = 0L
                while (received < total) {
                    val read = input.read(buffer, 0, minOf(buffer.size.toLong(), total - received).toInt())
                    if (read < 0) throw PeerException("Соединение прервано ($received из $total Б)")
                    out.write(buffer, 0, read)
                    received += read
                    windowBytes += read
                    val elapsed = clock() - windowStart
                    if (elapsed >= PROGRESS_INTERVAL_MS) {
                        ensureStillWanted()
                        val speed = windowBytes * 1000L / elapsed
                        update(item.id) { it.copy(downloadedBytes = received, speedBytesPerSec = speed) }
                        windowStart = clock()
                        windowBytes = 0L
                    }
                }
            }
            ensureStillWanted()

            if (item.tth != null) {
                update(item.id) { it.copy(status = TransferStatus.VERIFYING, downloadedBytes = received) }
                val actual = part.inputStream().buffered().use { TigerTree.hash(it) }
                if (!actual.equals(item.tth, ignoreCase = true)) {
                    part.delete()
                    throw PeerException("TTH не совпал: файл повреждён", retryable = false)
                }
            }
            complete(part, received)
        }

        private fun complete(part: File, size: Long) {
            // A new file list replaces the old one.
            if (item.remotePath == PeerSession.FILE_LIST) File(downloadsDir, sanitizeFileName(item.fileName)).delete()
            val target = freeDestination(item.fileName)
            if (!part.renameTo(target)) throw PeerException("Не удалось сохранить файл", retryable = false)
            closers.remove(item.id)
            update(item.id) {
                it.copy(
                    status = TransferStatus.COMPLETED,
                    downloadedBytes = size,
                    totalBytes = size,
                    speedBytesPerSec = 0L,
                    localPath = target.absolutePath,
                    errorMessage = null
                )
            }
            save()
            Trace.log("QUEUE ${item.peerNick}: скачан ${target.name} ($size Б)")
            AppDebugLog.info("Transfer", "Загрузка завершена: ${target.name} ($size Б)")
        }

        override fun fail(reason: String, retryable: Boolean) {
            closers.remove(item.id)
            val current = _items.value.find { it.id == item.id } ?: return
            if (!current.status.isActive) return
            AppDebugLog.warn("Transfer", "${current.fileName} от ${current.peerNick}: $reason")
            val downloaded = partFile(item).length()
            // Progress since the last attempt resets the retry counter.
            val attempts = if (downloaded > offset) 0 else current.attempts
            if (retryable && attempts < MAX_ATTEMPTS) {
                update(item.id) {
                    it.copy(
                        status = TransferStatus.QUEUED,
                        attempts = attempts,
                        nextAttemptAtMillis = clock() + backoff(attempts),
                        downloadedBytes = downloaded,
                        speedBytesPerSec = 0L,
                        errorMessage = "$reason. Повтор через ${backoff(attempts) / 1000} с"
                    )
                }
                save()
            } else {
                finish(item.id, TransferStatus.FAILED, reason)
            }
        }

        private fun ensureStillWanted() {
            val status = _items.value.find { it.id == item.id }?.status
            if (status == null || !status.isActive) throw PeerException("Отменено", retryable = false)
        }
    }

    fun cancel(itemId: Long) {
        finish(itemId, TransferStatus.CANCELLED, null)
        closers.remove(itemId)?.invoke()
    }

    /** Puts the item back into the queue; downloaded data is kept and resumed. */
    fun retry(itemId: Long) {
        update(itemId) {
            if (it.status.isPending) it
            else it.copy(status = TransferStatus.QUEUED, errorMessage = null, attempts = 0, nextAttemptAtMillis = 0L)
        }
        save()
    }

    fun retryAllFailed(): Int {
        val failed = _items.value.filter { it.status == TransferStatus.FAILED }
        failed.forEach { retry(it.id) }
        return failed.size
    }

    fun remove(itemId: Long) {
        val item = _items.value.find { it.id == itemId } ?: return
        closers.remove(itemId)?.invoke()
        _items.update { list -> list.filterNot { it.id == itemId } }
        if (item.status != TransferStatus.COMPLETED) deletePartIfUnused(item)
        save()
    }

    fun clearCompleted() {
        _items.value
            .filter { it.status == TransferStatus.COMPLETED || it.status == TransferStatus.CANCELLED }
            .forEach { remove(it.id) }
    }

    private fun finish(itemId: Long, status: TransferStatus, reason: String?) {
        update(itemId) { it.copy(status = status, speedBytesPerSec = 0L, errorMessage = reason) }
        save()
    }

    private fun update(id: Long, transform: (TransferItem) -> TransferItem) {
        _items.update { list -> list.map { if (it.id == id) transform(it) else it } }
    }

    /** Files with the same TTH share partial data, so another source can resume it. */
    private fun partFile(item: TransferItem): File {
        val key = item.tth?.uppercase() ?: "${item.peerNick.lowercase()}\u0000${item.remotePath}"
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
        return File(partsDir, digest.take(16).joinToString("") { "%02x".format(it) })
    }

    private fun deletePartIfUnused(item: TransferItem) {
        val part = partFile(item)
        if (_items.value.none { it.status != TransferStatus.COMPLETED && partFile(it) == part }) part.delete()
    }

    private fun freeDestination(name: String): File {
        val safe = sanitizeFileName(name)
        val base = safe.substringBeforeLast('.')
        val extension = safe.removePrefix(base)
        return generateSequence(0) { it + 1 }
            .map { File(downloadsDir, if (it == 0) safe else "$base ($it)$extension") }
            .first { !it.exists() }
    }

    @Synchronized
    private fun save() {
        val text = _items.value.joinToString("\n") { item ->
            listOf(
                item.id, item.hubKey, item.peerNick, item.fileName, item.remotePath, item.tth.orEmpty(),
                item.totalBytes, item.downloadedBytes, item.status.name, item.errorMessage.orEmpty(),
                item.localPath.orEmpty()
            ).joinToString("\t") { URLEncoder.encode(it.toString(), "UTF-8") }
        }
        runCatching {
            val temp = File(downloadsDir, ".queue.tmp")
            temp.writeText(text)
            if (!temp.renameTo(queueFile)) queueFile.writeText(text)
        }.onFailure { AppDebugLog.error("Transfer", "Не удалось сохранить очередь", it) }
    }

    private fun load(): List<TransferItem> {
        if (!queueFile.exists()) return emptyList()
        return queueFile.readLines().mapNotNull { line ->
            runCatching {
                val f = line.split('\t').map { URLDecoder.decode(it, "UTF-8") }
                val status = TransferStatus.valueOf(f[8])
                TransferItem(
                    id = f[0].toLong(),
                    hubKey = f[1],
                    peerNick = f[2],
                    fileName = f[3],
                    remotePath = f[4],
                    tth = f[5].ifBlank { null },
                    totalBytes = f[6].toLong(),
                    downloadedBytes = f[7].toLong(),
                    status = if (status.isActive) TransferStatus.QUEUED else status,
                    errorMessage = f[9].ifBlank { null },
                    localPath = f[10].ifBlank { null }
                )
            }.getOrNull()
        }
    }

    /** Prevents path traversal and hidden files. */
    internal fun sanitizeFileName(raw: String): String = raw
        .substringAfterLast('/')
        .substringAfterLast('\\')
        .replace(Regex("[\\u0000-\\u001F<>:\"|?*]"), "_")
        .trim()
        .trimStart('.')
        .take(160)
        .ifEmpty { "download.bin" }

    private fun backoff(attempt: Int): Long = (15_000L shl (attempt - 1).coerceIn(0, 5)).coerceAtMost(300_000L)

    companion object {
        const val WAITING_FOR_PEER = "Ждём пользователя: его нет на хабе или хаб отключён"
        const val MAX_ATTEMPTS = 8
        private const val PROGRESS_INTERVAL_MS = 350L
        private const val BUFFER_BYTES = 64 * 1024
    }
}
