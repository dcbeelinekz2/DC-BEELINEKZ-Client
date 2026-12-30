package kz.beelinekz.beedc.protocol

import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * Text encodings met on DC++ hubs: UTF-8, Windows-1251 and KOI8-R, often mixed
 * on one hub and even in one line, plus double-encoded UTF-8.
 */
object ChatCharset {
    val CP1251: Charset = Charset.forName("windows-1251")
    private val KOI8: Charset = Charset.forName("KOI8-R")
    private const val COMMON_LETTERS = "оеаинтсрвл"

    /** Decodes word by word, so a CP1251 nick does not spoil a UTF-8 message. */
    fun decode(bytes: ByteArray): String {
        strictUtf8(bytes)?.let { return repairDoubleUtf8(it) }
        val out = StringBuilder(bytes.size)
        var start = 0
        // The legacy encoding is chosen once per line from all of its non-UTF-8 words.
        val legacy = detectLegacy(bytes)
        for (i in 0..bytes.size) {
            if (i < bytes.size && bytes[i] != ' '.code.toByte()) continue
            val word = bytes.copyOfRange(start, i)
            out.append(strictUtf8(word)?.let(::repairDoubleUtf8) ?: String(word, legacy))
            if (i < bytes.size) out.append(' ')
            start = i + 1
        }
        return out.toString()
    }

    /** True for valid UTF-8 with non-ASCII text, false for legacy bytes, null for plain ASCII. */
    fun looksUtf8(bytes: ByteArray): Boolean? =
        if (bytes.all { it >= 0 }) null else strictUtf8(bytes) != null

    /** Encodes in [preferred], or in UTF-8 when it cannot represent the text (Kazakh letters, emoji). */
    fun encode(text: String, preferred: Charset): ByteArray =
        if (preferred.newEncoder().canEncode(text)) text.toByteArray(preferred) else text.toByteArray(Charsets.UTF_8)

    private fun strictUtf8(bytes: ByteArray): String? = runCatching {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    }.getOrNull()

    private fun detectLegacy(bytes: ByteArray): Charset {
        if (bytes.count { it < 0 } < 4) return CP1251
        fun score(charset: Charset) = String(bytes, charset).count { it in COMMON_LETTERS }
        // Read in the wrong one of the two, Russian text comes out in capitals, so only
        // lowercase letters count. Windows-1251 is far more common and wins ties.
        return if (score(KOI8) > score(CP1251) * 1.5 + 1) KOI8 else CP1251
    }

    /** "РџСЂРёРІРµС‚" → "Привет": UTF-8 read as CP1251 and sent again as UTF-8. */
    private fun repairDoubleUtf8(text: String): String {
        val markers = text.count { it == 'Р' || it == 'С' }
        val letters = text.count { it.code > 127 }
        if (markers < 2 || markers * 3 < letters) return text
        if (!CP1251.newEncoder().canEncode(text)) return text
        return strictUtf8(text.toByteArray(CP1251)) ?: text
    }

    /** Capitalises the first letter of a message, also after a "Nick: " reply prefix. */
    fun capitalizeMessage(text: String, nicks: Set<String> = emptySet()): String {
        if (text.startsWith("/")) return text
        val replyEnd = text.indexOf(": ").let { if (it > 0 && text.substring(0, it) in nicks) it + 2 else 0 }
        val body = text.substring(replyEnd)
        val firstWord = body.substringBefore(' ')
        if (body.isEmpty() || "://" in firstWord || firstWord.startsWith("magnet:") || firstWord.startsWith("www.")) {
            return text
        }
        return text.substring(0, replyEnd) + body.replaceFirstChar { it.uppercaseChar() }
    }
}
