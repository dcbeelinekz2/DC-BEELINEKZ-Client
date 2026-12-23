package com.example.protocol

import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

enum class HubProtocol(val label: String, val defaultPort: Int) {
    NMDC("NMDC", 411),
    ADC("ADC", 2780),
    ADCS("ADCS (TLS)", 2781)
}

object AdcProtocol {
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
     * Generates a valid 39-character Base32 Tiger-length CID/PID derived from seed text.
     */
    fun generatePidAndCid(seed: String): Pair<String, String> {
        val md = MessageDigest.getInstance("SHA-256")
        val pidBytes = md.digest(seed.toByteArray(Charsets.UTF_8)).copyOf(24)
        val cidBytes = md.digest(pidBytes).copyOf(24)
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
            "VE${escapeField("BeeDC\\1.0")}",
            "SS${shareBytes.coerceAtLeast(0L)}",
            "SL2",
            "HN1",
            "HR0",
            "HO0"
        )
        if (description.isNotBlank()) parts.add("DE${escapeField(description)}")
        if (email.isNotBlank()) parts.add("EM${escapeField(email)}")
        if (mode == ConnectionMode.ACTIVE) parts.add("SUADC0")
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

    sealed interface AdcEvent {
        data class Supports(val features: List<String>) : AdcEvent
        data class AssignSid(val sid: String) : AdcEvent
        data class HubInfo(val name: String, val topic: String) : AdcEvent
        data class UserInfo(val sid: String, val fields: Map<String, String>) : AdcEvent
        data class UserQuit(val sid: String) : AdcEvent
        data class PublicMessage(val fromSid: String, val text: String, val isAction: Boolean) : AdcEvent
        data class PrivateMessage(val fromSid: String, val text: String) : AdcEvent
        data class SearchResultEvent(val fromSid: String, val result: SearchResult) : AdcEvent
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
