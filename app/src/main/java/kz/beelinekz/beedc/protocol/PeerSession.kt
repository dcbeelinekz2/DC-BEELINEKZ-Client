package kz.beelinekz.beedc.protocol

import java.io.BufferedInputStream
import java.io.InputStream
import java.io.OutputStream
import kz.beelinekz.beedc.util.AppDebugLog
import java.net.Socket
import java.nio.charset.Charset
import java.util.concurrent.Semaphore
import kotlin.random.Random

/** What we know about a peer connection before (or after) its handshake. */
data class PeerExpectation(
    val hubKey: String,
    val peerNick: String,
    val myNick: String,
    val myCid: String = "",
    val token: String = "",
    /** Hub encoding: peers look nicks up in it. */
    val charset: Charset = Charsets.UTF_8
)

/** One queued file claimed by a connection. */
interface Download {
    val remotePath: String
    val tth: String?
    /** Bytes already on disk; the transfer resumes from here. */
    val offset: Long

    /** Stores [length] bytes starting at [offset] and verifies the result. */
    fun receive(input: InputStream, length: Long)
    fun fail(reason: String, retryable: Boolean)
    /** [close] aborts the connection when the user cancels the transfer. */
    fun attach(close: () -> Unit)
}

interface DownloadSource {
    /** Takes the next queued file for this peer, or null if there is none or the peer is busy. */
    fun claim(hubKey: String, peerNick: String): Download?
}

/** A shared file or generated file list offered to peers. */
class Upload(
    val label: String,
    val size: Long,
    val isFileList: Boolean,
    val open: () -> InputStream?
)

interface UploadSource {
    fun find(identifier: String): Upload?
}

/**
 * Complete client-to-client protocol (NMDC and ADC), for both directions and
 * both connection roles. Blocking; run it on an IO thread.
 */
class PeerSession(
    private val downloads: DownloadSource,
    private val uploads: UploadSource,
    private val expectations: (nickOrToken: String) -> PeerExpectation?,
    private val onUpload: (String) -> Unit = {},
    private val uploadSlots: Semaphore = Semaphore(DEFAULT_SLOTS)
) {
    /** A peer connected to our listener. */
    fun serveIncoming(socket: Socket) = run(socket) { wire ->
        val buffered = wire.input as BufferedInputStream
        buffered.mark(1)
        val first = buffered.read()
        buffered.reset()
        when (first) {
            '$'.code -> nmdc(wire, outgoing = null)
            'C'.code -> adc(wire, outgoing = null)
        }
    }

    /**
     * A socket we opened ourselves. [speakFirst] is false only for the waiting
     * side of a NAT traversal connection.
     */
    fun runOutgoing(socket: Socket, expectation: PeerExpectation, isAdc: Boolean, speakFirst: Boolean = true) =
        run(socket) { wire ->
            val outgoing = expectation.takeIf { speakFirst }
            val preset = expectation.takeUnless { speakFirst }
            if (isAdc) adc(wire, outgoing, preset) else nmdc(wire, outgoing, preset)
        }

    private fun run(socket: Socket, block: (PeerWire) -> Unit) {
        socket.use {
            socket.soTimeout = READ_TIMEOUT_MS
            socket.tcpNoDelay = true
            val input = BufferedInputStream(socket.getInputStream(), BUFFER_BYTES)
            block(PeerWire(socket, input, socket.getOutputStream()))
        }
    }

    // ---- NMDC ------------------------------------------------------------

    private fun nmdc(wire: PeerWire, outgoing: PeerExpectation?, preset: PeerExpectation? = null) {
        var expectation = outgoing ?: preset
        expectation?.let { wire.charset = it.charset }
        var peerNick = outgoing?.peerNick.orEmpty()
        var peerLock: String? = null
        var peerSupportsTth = false
        var peerDirection: String? = null
        var peerNumber = 0
        var gotKey = false
        var download: Download? = null
        var myNumber = 0
        var sentChoice = false

        fun sendGreeting(nick: String) {
            val charset = wire.charset
            wire.send("\$MyNick ${NmdcProtocol.sanitizeNick(nick)}", charset)
            wire.send("\$Lock $LOCK Pk=BeeDC", charset)
        }

        fun sendChoice() {
            val lock = peerLock ?: return
            if (sentChoice) return
            sentChoice = true
            // Only download from peers we actually asked to connect.
            download = expectation?.let { downloads.claim(it.hubKey, peerNick) }
            download?.attach(wire::close)
            myNumber = if (download != null) Random.nextInt(10_000, 32_000) else 1
            wire.send("\$Supports MiniSlots XmlBZList ADCGet TTHF")
            wire.send("\$Direction ${if (download != null) "Download" else "Upload"} $myNumber")
            wire.send("\$Key ${NmdcProtocol.lockToKey(lock)}", Charsets.ISO_8859_1)
        }

        if (outgoing != null) sendGreeting(outgoing.myNick)

        try {
            while (!(gotKey && peerDirection != null)) {
                val line = wire.read() ?: throw PeerException("Пир закрыл соединение во время рукопожатия")
                when {
                    line.startsWith("\$MyNick ") -> {
                        peerNick = line.removePrefix("\$MyNick ").trim()
                        if (outgoing == null) {
                            expectation = preset ?: expectations(peerNick)
                            expectation?.let { wire.charset = it.charset }
                            sendGreeting(expectation?.myNick ?: "BeeUser")
                        }
                    }
                    line.startsWith("\$Lock ") -> {
                        peerLock = line.removePrefix("\$Lock ").substringBefore(" Pk=")
                        sendChoice()
                    }
                    line.startsWith("\$Supports ") -> peerSupportsTth = line.contains("TTHF", ignoreCase = true) ||
                        line.contains("ADCGet", ignoreCase = true)
                    line.startsWith("\$Direction ") -> {
                        val parts = line.split(' ')
                        peerDirection = parts.getOrNull(1)
                        peerNumber = parts.getOrNull(2)?.toIntOrNull() ?: 0
                    }
                    line.startsWith("\$Key ") -> gotKey = true
                    line.startsWith("\$MaxedOut") -> throw PeerException("У пользователя нет свободных слотов")
                    line.startsWith("\$Error ") -> throw PeerException(line.removePrefix("\$Error "))
                }
            }
            sendChoice()

            val wantsDownload = peerDirection.equals("Download", ignoreCase = true)
            val current = download
            if (current != null && (!wantsDownload || myNumber > peerNumber)) {
                downloadLoop(current, expectation?.hubKey.orEmpty(), peerNick) { nmdcGet(wire, it, peerSupportsTth) }
            } else {
                current?.fail("Пир сам запросил загрузку, повторим позже", retryable = true)
                download = null
                if (wantsDownload) nmdcUpload(wire)
            }
        } catch (e: Exception) {
            AppDebugLog.warn("C2C", "$peerNick: ${describe(e)}")
            download?.fail(describe(e), (e as? PeerException)?.retryable ?: true)
        }
    }

    private fun nmdcGet(wire: PeerWire, download: Download, supportsTth: Boolean) {
        val target = when {
            isFileList(download.remotePath) -> FILE_LIST
            download.tth != null && supportsTth -> "TTH/${download.tth}"
            else -> download.remotePath.replace('\\', '/')
        }
        fun request(name: String): String {
            wire.send("\$ADCGET file ${NmdcEscape.escape(name)} ${download.offset} -1")
            return wire.read() ?: throw PeerException("Пир закрыл соединение до начала передачи")
        }
        var response = request(target)
        if (target.startsWith("TTH/") && response.startsWith("\$Error ")) {
            response = request(download.remotePath.replace('\\', '/'))
        }
        when {
            response.startsWith("\$MaxedOut") -> throw PeerException("У пользователя нет свободных слотов")
            response.startsWith("\$Error ") -> {
                val reason = response.removePrefix("\$Error ")
                throw PeerException(reason, retryable = !reason.contains("Not Available", ignoreCase = true))
            }
            !response.startsWith("\$ADCSND ") -> throw PeerException("Неожиданный ответ пира: ${response.take(80)}")
        }
        receive(wire, download, NmdcEscape.split(response))
    }

    private fun nmdcUpload(wire: PeerWire) {
        var holdsSlot = false
        try {
            while (true) {
                val line = wire.read() ?: return
                if (!line.startsWith("\$ADCGET ")) continue
                val tokens = NmdcEscape.split(line)
                val upload = tokens.getOrNull(2)?.takeIf { tokens[1] == "file" }?.let(uploads::find)
                if (upload == null) {
                    wire.send("\$Error File Not Available")
                    continue
                }
                if (!upload.isFileList && !holdsSlot) {
                    holdsSlot = uploadSlots.tryAcquire()
                    if (!holdsSlot) {
                        wire.send("\$MaxedOut")
                        return
                    }
                }
                send(wire, upload, tokens) { start, length ->
                    "\$ADCSND file ${NmdcEscape.escape(tokens[2])} $start $length"
                }
            }
        } finally {
            if (holdsSlot) uploadSlots.release()
        }
    }

    // ---- ADC -------------------------------------------------------------

    private fun adc(wire: PeerWire, outgoing: PeerExpectation?, preset: PeerExpectation? = null) {
        wire.delimiter = '\n'
        var expectation = outgoing
        var download: Download? = null
        try {
            if (outgoing != null) {
                wire.send("CSUP ADBASE ADTIGR ADBZIP")
                awaitAdc(wire, "CSUP")
                wire.send("CINF ID${outgoing.myCid} TO${outgoing.token}")
                awaitAdc(wire, "CINF")
            } else {
                awaitAdc(wire, "CSUP")
                wire.send("CSUP ADBASE ADTIGR ADBZIP")
                val info = awaitAdc(wire, "CINF")
                val token = info.split(' ').firstOrNull { it.startsWith("TO") }?.drop(2).orEmpty()
                expectation = preset ?: expectations(token)
                if (expectation == null) {
                    wire.send("CSTA 240 Unknown\\stoken")
                    return
                }
                wire.send("CINF ID${expectation.myCid}")
            }

            val peer = expectation ?: return
            download = downloads.claim(peer.hubKey, peer.peerNick)
            download?.attach(wire::close)
            val current = download
            if (current != null) {
                downloadLoop(current, peer.hubKey, peer.peerNick) { adcGet(wire, it) }
            } else {
                adcUpload(wire)
            }
        } catch (e: Exception) {
            AppDebugLog.warn("C2C", "${expectation?.peerNick.orEmpty()}: ${describe(e)}")
            download?.fail(describe(e), (e as? PeerException)?.retryable ?: true)
        }
    }

    private fun awaitAdc(wire: PeerWire, command: String): String {
        while (true) {
            val line = wire.read() ?: throw PeerException("ADC-пир закрыл соединение во время рукопожатия")
            if (line.startsWith("$command ")) return line
            if (line.startsWith("CSTA ") && !line.startsWith("CSTA 0")) throw adcError(line)
        }
    }

    private fun adcGet(wire: PeerWire, download: Download) {
        val target = when {
            isFileList(download.remotePath) -> FILE_LIST
            download.tth != null -> "TTH/${download.tth}"
            else -> "/" + download.remotePath.replace('\\', '/').trimStart('/')
        }
        fun request(name: String): String {
            wire.send("CGET file ${AdcProtocol.escapeField(name)} ${download.offset} -1")
            return wire.read() ?: throw PeerException("ADC-пир закрыл соединение до начала передачи")
        }
        var response = request(target)
        if (target.startsWith("TTH/") && response.startsWith("CSTA 151")) {
            response = request("/" + download.remotePath.replace('\\', '/').trimStart('/'))
        }
        if (response.startsWith("CSTA ")) throw adcError(response)
        if (!response.startsWith("CSND ")) throw PeerException("Неожиданный ADC-ответ: ${response.take(80)}")
        receive(wire, download, response.split(' '))
    }

    private fun adcError(line: String): PeerException {
        val parts = line.split(' ')
        val code = parts.getOrNull(1).orEmpty().takeLast(2)
        val message = parts.getOrNull(2)?.let(AdcProtocol::unescapeField) ?: "Ошибка ADC $code"
        return PeerException(message, retryable = code != "51")
    }

    private fun adcUpload(wire: PeerWire) {
        var holdsSlot = false
        try {
            while (true) {
                val line = wire.read() ?: return
                if (!line.startsWith("CGET ")) continue
                val tokens = line.split(' ').map(AdcProtocol::unescapeField)
                val upload = tokens.getOrNull(2)?.takeIf { tokens[1] == "file" }?.let(uploads::find)
                if (upload == null) {
                    wire.send("CSTA 151 File\\sNot\\sAvailable")
                    continue
                }
                if (!upload.isFileList && !holdsSlot) {
                    holdsSlot = uploadSlots.tryAcquire()
                    if (!holdsSlot) {
                        wire.send("CSTA 153 Slots\\sfull")
                        return
                    }
                }
                send(wire, upload, tokens) { start, length ->
                    "CSND file ${AdcProtocol.escapeField(tokens[2])} $start $length"
                }
            }
        } finally {
            if (holdsSlot) uploadSlots.release()
        }
    }

    // ---- shared ----------------------------------------------------------

    /** Keeps the connection open while there are more queued files for this peer. */
    private fun downloadLoop(first: Download, hubKey: String, peerNick: String, get: (Download) -> Unit) {
        var current: Download? = first
        while (current != null) {
            try {
                get(current)
            } catch (e: Exception) {
                current.fail(describe(e), (e as? PeerException)?.retryable ?: true)
                return
            }
            current = downloads.claim(hubKey, peerNick)
        }
    }

    /** [response] ends with `<start> <length>` in both protocols. */
    private fun receive(wire: PeerWire, download: Download, response: List<String>) {
        val start = response.getOrNull(response.size - 2)?.toLongOrNull()
        val length = response.lastOrNull()?.toLongOrNull()
        if (start != download.offset || length == null || length < 0) {
            throw PeerException("Пир прислал неверный диапазон файла")
        }
        download.receive(wire.input, length)
    }

    private fun send(
        wire: PeerWire,
        upload: Upload,
        request: List<String>,
        header: (start: Long, length: Long) -> String
    ) {
        val start = (request.getOrNull(3)?.toLongOrNull() ?: 0L).coerceIn(0L, upload.size)
        val requested = request.getOrNull(4)?.toLongOrNull() ?: -1L
        val available = upload.size - start
        val length = if (requested >= 0L) minOf(requested, available) else available
        val stream = upload.open() ?: throw PeerException("Не удалось открыть ${upload.label}")
        stream.use {
            skipFully(it, start)
            wire.send(header(start, length))
            copy(it, wire.output, length)
        }
        onUpload("Отправлено: ${upload.label}")
    }

    private fun copy(input: InputStream, output: OutputStream, length: Long) {
        val buffer = ByteArray(BUFFER_BYTES)
        var remaining = length
        while (remaining > 0L) {
            val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
            if (read < 0) throw PeerException("Файл изменился во время отдачи")
            output.write(buffer, 0, read)
            remaining -= read
        }
        output.flush()
    }

    private fun skipFully(input: InputStream, count: Long) {
        var remaining = count
        while (remaining > 0L) {
            val skipped = input.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                if (input.read() < 0) throw PeerException("Файл короче запрошенного смещения")
                remaining--
            }
        }
    }

    private fun describe(e: Exception): String = e.message?.ifBlank { null } ?: e.javaClass.simpleName

    private fun isFileList(path: String) = path.equals(FILE_LIST, ignoreCase = true)

    companion object {
        const val FILE_LIST = "files.xml.bz2"
        const val DEFAULT_SLOTS = 3
        private const val LOCK = "EXTENDEDPROTOCOLABCABCABCABCABCABC"
        private const val READ_TIMEOUT_MS = 30_000
        private const val BUFFER_BYTES = 64 * 1024
    }
}
