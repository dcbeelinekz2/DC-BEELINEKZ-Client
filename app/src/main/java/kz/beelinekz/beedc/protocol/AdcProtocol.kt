package kz.beelinekz.beedc.protocol

import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

enum class HubProtocol(val label: String, val defaultPort: Int) {
    NMDC("NMDC", 411),
    NMDCS("NMDCS (TLS)", 411),
    ADC("ADC", 2780),
    ADCS("ADCS (TLS)", 2781);

    fun isNmdcFamily(): Boolean = this == NMDC || this == NMDCS
    fun isTls(): Boolean = this == NMDCS || this == ADCS
}

object AdcProtocol {
    /** Client-to-client connections are plain TCP. */
    private const val C2C_PROTOCOL = "ADC/1.0"
    private val base32Chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".toCharArray()
    private val idGen = AtomicLong(10_000L)

    fun escapeField(raw: String): String = raw
        .replace("\\", "\\\\")
        .replace(" ", "\\s")
        .replace("\r\n", "\\n")
        .replace("\n", "\\n")
        .replace("\r", "\\n")

    fun unescapeField(raw: String): String {
        val sb = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            if (ch == '\\' && i + 1 < raw.length) {
                when (raw[i + 1]) {
                    's' -> sb.append(' ')
                    'n' -> sb.append('\n')
                    '\\' -> sb.append('\\')
                    else -> sb.append(raw[i + 1])
                }
                i += 2
            } else {
                sb.append(ch)
                i++
            }
        }
        return sb.toString()
    }

    /**
     * Derives a stable PID from [seed]; the CID is Tiger(PID) as required by ADC hubs.
     */
    fun generatePidAndCid(seed: String): Pair<String, String> {
        val md = MessageDigest.getInstance("SHA-256")
        val pidBytes = md.digest(seed.toByteArray(Charsets.UTF_8)).copyOf(24)
        val cidBytes = TigerTree.tiger(pidBytes)
        return toBase32(pidBytes).take(39) to toBase32(cidBytes).take(39)
    }

    internal fun toBase32(bytes: ByteArray): String {
        val sb = StringBuilder((bytes.size * 8 + 4) / 5)
        var buffer = 0
        var bitsLeft = 0
        for (b in bytes) {
            buffer = (buffer shl 8) or (b.toInt() and 0xFF)
            bitsLeft += 8
            while (bitsLeft >= 5) {
                val index = (buffer ushr (bitsLeft - 5)) and 0x1F
                sb.append(base32Chars[index])
                bitsLeft -= 5
            }
        }
        if (bitsLeft > 0) {
            val index = (buffer shl (5 - bitsLeft)) and 0x1F
            sb.append(base32Chars[index])
        }
        return sb.toString()
    }

    /** Unpredictable token that lets us recognise an incoming client connection. */
    fun newToken(): String = java.util.UUID.randomUUID().toString().take(8)

    fun buildSupports(): String = "HSUP ADBASE ADTIGR ADUCMD\n"

    fun buildIdentify(
        sid: String,
        cid: String,
        pid: String,
        nick: String,
        description: String,
        shareBytes: Long,
        email: String,
        mode: ConnectionMode
    ): String {
        val parts = mutableListOf(
            "BINF $sid",
            "ID$cid",
            "PD$pid",
            "NI${escapeField(nick)}",
            "VE${escapeField("BeeDC ${NmdcProtocol.CLIENT_VERSION_TAG}")}",
            "SS${shareBytes.coerceAtLeast(0L)}",
            "SL2",
            "HN1",
            "HR0",
            "HO0"
        )
        if (description.isNotBlank()) parts.add("DE${escapeField(description)}")
        if (email.isNotBlank()) parts.add("EM${escapeField(email)}")
        if (mode == ConnectionMode.ACTIVE) {
            parts.add("I40.0.0.0")
            parts.add("SUTCP4")
        } else {
            parts.add("I40.0.0.0")
            parts.add("SUNAT0")
        }
        return parts.joinToString(" ") + "\n"
    }

    fun buildPublicChat(mySid: String, message: String): String =
        "BMSG $mySid ${escapeField(message)}\n"

    fun buildPrivateMessage(mySid: String, targetSid: String, message: String): String =
        "DMSG $mySid $targetSid ${escapeField(message)}\n"

    fun buildSearch(
        mySid: String,
        query: String,
        fileType: SearchFileType,
        minSizeBytes: Long,
        token: String = "T${System.currentTimeMillis() % 10000}"
    ): String {
        val parts = mutableListOf("BSCH $mySid", "TO$token")
        if (fileType == SearchFileType.TTH) {
            parts.add("TR${query.trim().removePrefix("TTH:")}")
        } else {
            query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.forEach { term ->
                parts.add("AN${escapeField(term)}")
            }
            if (minSizeBytes > 0L) parts.add("GE$minSizeBytes")
            if (fileType == SearchFileType.FOLDER) parts.add("TY2")
            else if (fileType != SearchFileType.ANY) parts.add("TY1")
        }
        return parts.joinToString(" ") + "\n"
    }

    fun buildConnectToMe(
        mySid: String,
        targetSid: String,
        port: Int,
        token: String
    ): String {
        return "DCTM $mySid $targetSid $C2C_PROTOCOL $port $token\n"
    }

    fun buildRevConnectToMe(
        mySid: String,
        targetSid: String,
        token: String
    ): String {
        return "DRCM $mySid $targetSid $C2C_PROTOCOL $token\n"
    }

    fun buildNat(command: String, mySid: String, targetSid: String, port: Int, token: String): String =
        "$command $mySid $targetSid $C2C_PROTOCOL $port $token\n"

    fun buildSearchResponse(
        mySid: String,
        targetSid: String,
        fileName: String,
        sizeBytes: Long,
        tth: String,
        freeSlots: Int,
        token: String
    ): String =
        "DRES $mySid $targetSid FN${escapeField(fileName)} SI$sizeBytes SL$freeSlots TR$tth TO$token\n"

    sealed interface AdcEvent {
        data class Supports(val features: List<String>) : AdcEvent
        data class AssignSid(val sid: String) : AdcEvent
        data class HubInfo(val name: String, val topic: String) : AdcEvent
        data class UserInfo(val sid: String, val fields: Map<String, String>) : AdcEvent
        data class UserQuit(val sid: String) : AdcEvent
        data class PublicMessage(val fromSid: String, val text: String, val isAction: Boolean) : AdcEvent
        data class PrivateMessage(val fromSid: String, val text: String) : AdcEvent
        data class SearchResultEvent(val fromSid: String, val result: SearchResult) : AdcEvent
        data class SearchRequest(
            val fromSid: String,
            val terms: List<String>,
            val minSizeBytes: Long,
            val fileType: SearchFileType,
            val token: String
        ) : AdcEvent
        data class ConnectToMe(
            val fromSid: String,
            val proto: String,
            val port: Int,
            val token: String
        ) : AdcEvent
        data class RevConnectToMe(
            val fromSid: String,
            val proto: String,
            val token: String
        ) : AdcEvent
        data class Nat(
            val fromSid: String,
            val toSid: String,
            val proto: String,
            val port: Int,
            val token: String,
            val isReply: Boolean
        ) : AdcEvent
        data class Status(val severity: Int, val code: String, val message: String) : AdcEvent
        data class PasswordRequired(val salt: String) : AdcEvent
    }

    fun parseLine(rawLine: String): AdcEvent? {
        val line = rawLine.trimEnd('\r', '\n')
        if (line.length < 4) return null
        val cmd = line.substring(0, 4)
        val tokens = if (line.length > 5) line.substring(5).split(' ').filter { it.isNotEmpty() } else emptyList()

        return when (cmd) {
            "ISUP" -> AdcEvent.Supports(tokens)
            "ISID" -> tokens.firstOrNull()?.let { AdcEvent.AssignSid(it) }
            "IINF" -> {
                val map = parseNamedFields(tokens)
                AdcEvent.HubInfo(
                    name = map["NI"]?.let(::unescapeField).orEmpty(),
                    topic = map["DE"]?.let(::unescapeField).orEmpty()
                )
            }
            "BINF" -> {
                if (tokens.isEmpty()) return null
                val sid = tokens[0]
                val fields = parseNamedFields(tokens.drop(1))
                AdcEvent.UserInfo(sid, fields)
            }
            "IQUI" -> tokens.firstOrNull()?.let { AdcEvent.UserQuit(it) }
            "BMSG", "EMSG", "IMSG" -> {
                if (cmd == "IMSG") {
                    val text = tokens.joinToString(" ", transform = ::unescapeField)
                    if (text.isNotBlank()) AdcEvent.Status(0, "000", text) else null
                } else if (tokens.size >= 2) {
                    val fromSid = tokens[0]
                    val msgText = unescapeField(tokens[1])
                    val isAction = tokens.any { it == "ME1" }
                    AdcEvent.PublicMessage(fromSid, msgText, isAction)
                } else null
            }
            "DMSG" -> {
                if (tokens.size >= 3) {
                    val fromSid = tokens[0]
                    val msgText = unescapeField(tokens[2])
                    AdcEvent.PrivateMessage(fromSid, msgText)
                } else null
            }
            "DRES", "BRES" -> {
                if (tokens.size < 2) return null
                val fromSid = tokens[0]
                val fields = parseNamedFields(tokens.drop(2))
                val filePath = fields["FN"]?.let(::unescapeField) ?: return null
                val fileName = filePath.substringAfterLast('/').substringAfterLast('\\').ifEmpty { filePath }
                val size = fields["SI"]?.toLongOrNull() ?: 0L
                val slots = fields["SL"]?.toIntOrNull() ?: 0
                val tth = fields["TR"]?.ifBlank { null }
                AdcEvent.SearchResultEvent(
                    fromSid = fromSid,
                    result = SearchResult(
                        id = idGen.getAndIncrement(),
                        ownerNick = fromSid,
                        filePath = filePath,
                        fileName = fileName,
                        sizeBytes = size,
                        isDirectory = filePath.endsWith("/"),
                        freeSlots = slots,
                        totalSlots = slots.coerceAtLeast(1),
                        tth = tth,
                        hubName = "ADC"
                    )
                )
            }
            "BSCH", "FSCH", "DSCH" -> {
                if (tokens.isEmpty()) return null
                val fromSid = tokens[0]
                val terms = mutableListOf<String>()
                var minSize = 0L
                var token = "T0"
                var fileType = SearchFileType.ANY
                tokens.drop(1).forEach { tok ->
                    when {
                        tok.startsWith("AN") -> terms.add(unescapeField(tok.substring(2)))
                        tok.startsWith("TR") -> {
                            terms.add(tok.substring(2))
                            fileType = SearchFileType.TTH
                        }
                        tok.startsWith("GE") -> minSize = tok.substring(2).toLongOrNull() ?: 0L
                        tok.startsWith("TO") -> token = tok.substring(2)
                        tok == "TY2" -> fileType = SearchFileType.FOLDER
                    }
                }
                if (terms.isEmpty()) null
                else AdcEvent.SearchRequest(fromSid, terms, minSize, fileType, token)
            }
            "DCTM", "CTM" -> {
                if (tokens.size >= 5) {
                    AdcEvent.ConnectToMe(
                        fromSid = tokens[0],
                        proto = tokens[2],
                        port = tokens[3].toIntOrNull() ?: 0,
                        token = tokens[4]
                    )
                } else null
            }
            "DRCM", "RCM" -> {
                if (tokens.size >= 4) {
                    AdcEvent.RevConnectToMe(
                        fromSid = tokens[0],
                        proto = tokens[2],
                        token = tokens[3]
                    )
                } else null
            }
            "DNAT", "DRNT" -> {
                if (tokens.size < 5) return null
                AdcEvent.Nat(
                    fromSid = tokens[0],
                    toSid = tokens[1],
                    proto = tokens[2],
                    port = tokens[3].toIntOrNull() ?: return null,
                    token = tokens[4],
                    isReply = cmd == "DRNT"
                )
            }
            "IGPA" -> tokens.firstOrNull()?.let { AdcEvent.PasswordRequired(it) }
            "ISTA", "BSTA", "DSTA" -> {
                val startIdx = if (cmd == "ISTA") 0 else 1
                val codeToken = tokens.getOrNull(startIdx).orEmpty()
                val severity = codeToken.firstOrNull()?.digitToIntOrNull() ?: 0
                val msg = tokens.getOrNull(startIdx + 1)?.let(::unescapeField).orEmpty()
                AdcEvent.Status(severity, codeToken, msg)
            }
            else -> null
        }
    }

    private fun parseNamedFields(tokens: List<String>): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        for (tok in tokens) {
            if (tok.length >= 2) {
                map[tok.substring(0, 2)] = tok.substring(2)
            }
        }
        return map
    }

    /**
     * Strict UTF-8 check used by NMDC auto-encoding detection.
     * Falls back to Windows-1251 if byte sequences contain invalid UTF-8 Cyrillic bytes.
     */
    fun decodeAutoBytes(bytes: ByteArray): String {
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: Exception) {
            Charset.forName("windows-1251").decode(ByteBuffer.wrap(bytes)).toString()
        }
    }

    fun formatDuration(millis: Long): String {
        val totalSec = (millis / 1000L).coerceAtLeast(0L)
        val m = totalSec / 60L
        val s = totalSec % 60L
        return String.format(Locale.ROOT, "%02d:%02d", m, s)
    }
}
