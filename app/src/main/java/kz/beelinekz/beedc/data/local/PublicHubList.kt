package kz.beelinekz.beedc.data.local

import android.util.Xml
import kz.beelinekz.beedc.protocol.HubProtocol
import kz.beelinekz.beedc.protocol.NmdcProtocol
import kz.beelinekz.beedc.util.AppDebugLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.StringReader
import java.net.URL
import javax.net.ssl.HttpsURLConnection

data class PublicHubEntry(
    val name: String,
    val server: String,
    val protocol: HubProtocol,
    val description: String,
    val users: Int,
    val sharedBytes: Long,
    val country: String
)

data class PublicHubListPreset(
    val label: String,
    val url: String
)

/**
 * Fetches and parses public DC++ hub lists in plain XML or BZip2-compressed `.xml.bz2` format
 * (inspired by Android-DC++ 2026). Uses XXE-hardened XmlPullParser and Apache Commons Compress.
 */
object PublicHubListLoader {
    private const val CONNECT_TIMEOUT_MS = 12_000
    private const val READ_TIMEOUT_MS = 15_000
    private const val MAX_RAW_BYTES = 8 * 1024 * 1024
    private const val MAX_XML_BYTES = 20 * 1024 * 1024
    private const val MAX_HUBS = 2_000

    val Presets = listOf(
        PublicHubListPreset("DCNF (.xml.bz2)", "https://dcnf.github.io/Hublist/hublist.xml.bz2"),
        PublicHubListPreset("dchublist.biz (.xml)", "https://dchublist.biz/?do=hublist&get=hublist.xml")
    )

    suspend fun fetch(urlString: String): List<PublicHubEntry> = withContext(Dispatchers.IO) {
        val clean = urlString.trim()
        require(clean.startsWith("https://", ignoreCase = true)) {
            "Поддерживаются только HTTPS-адреса списков хабов."
        }
        var conn: HttpsURLConnection? = null
        try {
            val url = URL(clean)
            conn = (url.openConnection() as HttpsURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "BeeDC-Android/2.0")
                setRequestProperty("Accept", "application/x-bzip2, text/xml, application/xml, */*")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code при загрузке списка хабов")
            }
            val rawBytes = readCapped(conn.inputStream, MAX_RAW_BYTES)
            val isBz2 = clean.endsWith(".bz2", ignoreCase = true) ||
                (rawBytes.size >= 3 && rawBytes[0] == 'B'.code.toByte() && rawBytes[1] == 'Z'.code.toByte() && rawBytes[2] == 'h'.code.toByte())
            val xmlBytes = if (isBz2) {
                BZip2CompressorInputStream(ByteArrayInputStream(rawBytes)).use { bz ->
                    readCapped(bz, MAX_XML_BYTES)
                }
            } else {
                rawBytes
            }
            val xmlText = String(xmlBytes, Charsets.UTF_8)
            val hubs = parseXml(xmlText)
            AppDebugLog.info(
                tag = "PublicHubs",
                message = "Загружено публичных хабов: ${hubs.size}",
                context = mapOf("url" to clean, "bz2" to isBz2.toString(), "bytes" to rawBytes.size.toString())
            )
            hubs
        } catch (e: Exception) {
            AppDebugLog.error(
                tag = "PublicHubs",
                message = "Ошибка загрузки списка хабов: ${e.message}",
                throwable = e,
                context = mapOf("url" to clean)
            )
            throw e
        } finally {
            conn?.disconnect()
        }
    }

    internal fun parseXml(rawXml: String): List<PublicHubEntry> {
        val parser = Xml.newPullParser()
        runCatching { parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false) }
        runCatching { parser.setFeature(XmlPullParser.FEATURE_VALIDATION, false) }
        runCatching { parser.setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { parser.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        parser.setInput(StringReader(rawXml))

        val result = mutableListOf<PublicHubEntry>()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT && result.size < MAX_HUBS) {
            if (event == XmlPullParser.START_TAG && parser.name.equals("Hub", ignoreCase = true)) {
                val serverRaw = parser.getAttributeValue(null, "Address")?.trim()
                    ?.ifEmpty { null }
                    ?: parser.getAttributeValue(null, "Server")?.trim().orEmpty()
                val parsed = NmdcProtocol.parseHubAddress(serverRaw)
                if (parsed != null) {
                    val name = parser.getAttributeValue(null, "Name")?.trim().orEmpty()
                        .ifEmpty { parsed.display }
                    val desc = parser.getAttributeValue(null, "Description")?.trim().orEmpty()
                    val users = parser.getAttributeValue(null, "Users")?.trim()?.toIntOrNull() ?: 0
                    val shared = parser.getAttributeValue(null, "Shared")?.trim()?.toLongOrNull() ?: 0L
                    val country = parser.getAttributeValue(null, "Country")?.trim().orEmpty()
                    result.add(
                        PublicHubEntry(
                            name = name,
                            server = parsed.dchubUri,
                            protocol = parsed.protocol,
                            description = desc,
                            users = users.coerceAtLeast(0),
                            sharedBytes = shared.coerceAtLeast(0L),
                            country = country
                        )
                    )
                }
            }
            event = parser.next()
        }
        return result
    }

    private fun readCapped(input: InputStream, maxBytes: Int): ByteArray {
        val baos = ByteArrayOutputStream(minOf(64 * 1024, maxBytes))
        val buf = ByteArray(32 * 1024)
        var total = 0
        while (true) {
            val read = input.read(buf)
            if (read <= 0) break
            total += read
            if (total > maxBytes) {
                throw IllegalStateException("Список хабов превышает безопасный лимит размера")
            }
            baos.write(buf, 0, read)
        }
        return baos.toByteArray()
    }
}
