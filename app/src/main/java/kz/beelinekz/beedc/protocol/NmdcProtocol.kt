package kz.beelinekz.beedc.protocol

import java.util.concurrent.atomic.AtomicLong

object NmdcProtocol {
    const val DEFAULT_HUB_PORT = 411
    const val CLIENT_VERSION = "1,0091"
    const val CLIENT_NAME = "BeeDC"
    const val CLIENT_VERSION_TAG = "2.2"

    private val idGenerator = AtomicLong(1L)
    private val escapedBytes = setOf(0, 5, 36, 96, 124, 126)

    /**
     * Parses `dchub://`, `nmdc://`, `adc://`, `adcs://`, or bare `host:port` into a validated hub address.
     */
    fun parseHubAddress(input: String): ParsedHubAddress? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null

        val protocol: HubProtocol
        val withoutScheme = when {
            trimmed.startsWith("dchub://", ignoreCase = true) -> {
                protocol = HubProtocol.NMDC
                trimmed.substring(8)
            }
            trimmed.startsWith("nmdcs://", ignoreCase = true) -> {
                protocol = HubProtocol.NMDCS
                trimmed.substring(8)
            }
            trimmed.startsWith("nmdc://", ignoreCase = true) -> {
                protocol = HubProtocol.NMDC
                trimmed.substring(7)
            }
            trimmed.startsWith("adcs://", ignoreCase = true) -> {
                protocol = HubProtocol.ADCS
                trimmed.substring(7)
            }
            trimmed.startsWith("adc://", ignoreCase = true) -> {
                protocol = HubProtocol.ADC
                trimmed.substring(6)
            }
            trimmed.contains("://") -> return null
            else -> {
                protocol = HubProtocol.NMDC
                trimmed
            }
        }.substringBefore("/").substringBefore("?").trim()

        if (withoutScheme.isEmpty() || withoutScheme.contains(' ')) return null

        val host: String
        val port: Int
        if (withoutScheme.startsWith("[")) {
            val closeIdx = withoutScheme.indexOf(']')
            if (closeIdx <= 1) return null
            host = withoutScheme.substring(1, closeIdx)
            val rest = withoutScheme.substring(closeIdx + 1)
            port = if (rest.startsWith(":")) {
                rest.substring(1).toIntOrNull() ?: return null
            } else {
                protocol.defaultPort
            }
        } else {
            val colonIdx = withoutScheme.lastIndexOf(':')
            if (colonIdx > 0) {
                host = withoutScheme.substring(0, colonIdx).trim()
                val portText = withoutScheme.substring(colonIdx + 1).trim()
                port = portText.toIntOrNull() ?: return null
            } else {
                host = withoutScheme
                port = protocol.defaultPort
            }
        }

        if (host.isEmpty() || port !in 1..65535) return null
        if (!host.matches(Regex("[a-zA-Z0-9._:\\-]+"))) return null

        return ParsedHubAddress(host = host, port = port, raw = trimmed, protocol = protocol)
    }

    /**
     * Computes the classic NMDC `$Key` response for a server `$Lock` challenge.
     */
    fun lockToKey(lock: String): String {
        val raw = lock.toByteArray(Charsets.ISO_8859_1)
        val len = raw.size
        if (len == 0) return ""

        val keyBytes = IntArray(len)
        for (i in 1 until len) {
            keyBytes[i] = (raw[i].toInt() and 0xFF) xor (raw[i - 1].toInt() and 0xFF)
        }
        keyBytes[0] = if (len >= 2) {
            (raw[0].toInt() and 0xFF) xor
                (raw[len - 1].toInt() and 0xFF) xor
                (raw[len - 2].toInt() and 0xFF) xor 5
        } else {
            (raw[0].toInt() and 0xFF) xor 5
        }

        val sb = StringBuilder(len * 2)
        for (i in 0 until len) {
            val b = keyBytes[i]
            val swapped = ((b shl 4) and 0xF0) or ((b ushr 4) and 0x0F)
            if (swapped in escapedBytes) {
                sb.append("/%DCN")
                sb.append(swapped.toString().padStart(3, '0'))
                sb.append("%/")
            } else {
                sb.append(swapped.toChar())
            }
        }
        return sb.toString()
    }

    fun sanitizeNick(raw: String): String =
        raw.replace(Regex("[|$\\s<>]"), "_").trim().take(32).ifEmpty { "BeeUser" }

    fun sanitizeField(raw: String): String =
        raw.replace("|", " ").replace("$", " ").trim()

    fun escapeChatText(raw: String): String =
        raw.replace("\r", " ")
            .replace("\n", " ")
            .replace("$", "&#36;")
            .replace("|", "&#124;")

    fun unescapeChatText(raw: String): String =
        raw.replace("&#36;", "$").replace("&#124;", "|")

    fun buildSupports(): String =
        "\$Supports NoGetINFO UserIP2 TTHSearch|"

    fun buildKey(lock: String): String =
        "\$Key ${lockToKey(lock)}|"

    fun buildValidateNick(nick: String): String =
        "\$ValidateNick ${sanitizeNick(nick)}|"

    fun buildPassword(password: String): String =
        "\$MyPass ${password.replace("|", "")}|"

    fun buildVersion(): String =
        "\$Version $CLIENT_VERSION|"

    fun buildGetNickList(): String =
        "\$GetNickList|"

    fun buildMyInfo(
        nick: String,
        description: String,
        connectionSpeed: String,
        email: String,
        shareBytes: Long,
        mode: ConnectionMode
    ): String {
        val safeNick = sanitizeNick(nick)
        val safeDesc = sanitizeField(description)
        val modeChar = if (mode == ConnectionMode.ACTIVE) "A" else "P"
        val tag = "<$CLIENT_NAME V:$CLIENT_VERSION_TAG,M:$modeChar,H:1/0/0,S:2>"
        val safeConn = sanitizeField(connectionSpeed).ifEmpty { "100" }
        val safeEmail = sanitizeField(email)
        val flagByte = (if (mode == ConnectionMode.ACTIVE) 0x01 else 0x21).toChar()
        return "\$MyINFO \$ALL $safeNick $safeDesc$tag\$ \$$safeConn$flagByte\$$safeEmail\$${shareBytes.coerceAtLeast(0L)}\$|"
    }

    fun buildPublicChat(nick: String, message: String): String =
        "<${sanitizeNick(nick)}> ${escapeChatText(message)}|"

    fun buildActionChat(nick: String, action: String): String =
        "<${sanitizeNick(nick)}> /me ${escapeChatText(action)}|"

    fun buildPrivateMessage(recipient: String, sender: String, message: String): String {
        val safeRec = sanitizeNick(recipient)
        val safeSender = sanitizeNick(sender)
        return "\$To: $safeRec From: $safeSender \$<$safeSender> ${escapeChatText(message)}|"
    }

    fun buildSearch(
        query: String,
        fileType: SearchFileType,
        minSizeBytes: Long,
        mode: ConnectionMode,
        myNick: String,
        activeIp: String,
        activePort: Int
    ): String {
        val safeQuery = query.trim().replace("|", " ").replace("$", " ").replace(" ", "$")
        val target = if (mode == ConnectionMode.ACTIVE && activeIp.isNotBlank() && activePort in 1..65535) {
            "$activeIp:$activePort"
        } else {
            "Hub:${sanitizeNick(myNick)}"
        }
        return if (fileType == SearchFileType.TTH) {
            val cleanTth = query.trim().removePrefix("TTH:")
            "\$Search $target F?T?0?9?TTH:$cleanTth|"
        } else {
            val sizeRestricted = if (minSizeBytes > 0L) "T" else "F"
            "\$Search $target $sizeRestricted?F?$minSizeBytes?${fileType.nmdcCode}?$safeQuery|"
        }
    }

    fun buildRevConnectToMe(myNick: String, remoteNick: String): String =
        "\$RevConnectToMe ${sanitizeNick(myNick)} ${sanitizeNick(remoteNick)}|"

    fun buildConnectToMe(targetNick: String, ip: String, port: Int): String =
        "\$ConnectToMe ${sanitizeNick(targetNick)} $ip:$port|"

    /** `N` asks the peer to start NAT traversal, `R` answers it. */
    fun buildNatConnectToMe(targetNick: String, ip: String, port: Int, role: String, myNick: String?): String {
        val sender = myNick?.let { " ${sanitizeNick(it)}" }.orEmpty()
        return "\$ConnectToMe ${sanitizeNick(targetNick)} $ip:$port$role$sender|"
    }

    fun buildSearchResult(
        myNick: String,
        remotePath: String,
        sizeBytes: Long,
        freeSlots: Int,
        totalSlots: Int,
        tth: String,
        hubName: String,
        targetNick: String? = null
    ): String {
        val dcPath = remotePath.replace('/', '\\')
        val sep = '\u0005'
        val hubField = if (tth.isNotBlank()) "TTH:$tth" else hubName.ifBlank { "BeeDC" }
        val suffix = if (targetNick != null) "$sep$targetNick" else ""
        return "\$SR ${sanitizeNick(myNick)} $dcPath$sep$sizeBytes $freeSlots/$totalSlots$sep$hubField$suffix|"
    }

    /** `<me> <ip>:<port>[N|R] [<sender>]`; a trailing `S` means TLS, which we do not speak. */
    private fun parseConnectToMe(payload: String): NmdcEvent? {
        val parts = payload.trim().split(" ")
        if (parts.size < 2) return null
        val endpoint = parts[1]
        val colon = endpoint.lastIndexOf(':')
        if (colon <= 0) return null
        val tail = endpoint.substring(colon + 1)
        val port = tail.takeWhile { it.isDigit() }.toIntOrNull() ?: return null
        val suffix = tail.dropWhile { it.isDigit() }
        if ('S' in suffix) return null
        return NmdcEvent.ConnectToMe(parts[0], endpoint.substring(0, colon), port, suffix, parts.getOrNull(2).orEmpty())
    }

    fun parseLine(rawLine: String): NmdcEvent? {
        val line = rawLine.trimStart('\r', '\n')
        if (line.isBlank()) return null

        return when {
            line.startsWith("\$Lock ") -> {
                val payload = line.substring(6)
                val pkIdx = payload.indexOf(" Pk=")
                if (pkIdx >= 0) {
                    NmdcEvent.Lock(
                        lock = payload.substring(0, pkIdx),
                        pk = payload.substring(pkIdx + 4)
                    )
                } else {
                    NmdcEvent.Lock(lock = payload, pk = "")
                }
            }
            line.startsWith("\$Supports ") -> {
                NmdcEvent.Supports(line.substring(10).trim().split(Regex("\\s+")).filter { it.isNotEmpty() })
            }
            line.startsWith("\$HubName ") -> NmdcEvent.HubName(unescapeChatText(line.substring(9).trim()))
            line.startsWith("\$HubTopic ") -> NmdcEvent.HubTopic(unescapeChatText(line.substring(10).trim()))
            line.startsWith("\$Hello ") -> NmdcEvent.Hello(line.substring(7).trim())
            line == "\$GetPass" -> NmdcEvent.GetPass
            line == "\$BadPass" -> NmdcEvent.BadPass
            line == "\$ValidateDenide" -> NmdcEvent.ValidateDenied
            line.startsWith("\$LogedIn") -> NmdcEvent.LogedIn
            line.startsWith("\$ForceMove ") -> NmdcEvent.ForceMove(line.substring(11).trim())
            line.startsWith("\$NickList ") -> {
                val nicks = line.substring(10).split("$$").map { it.trim() }.filter { it.isNotEmpty() }
                NmdcEvent.NickList(nicks)
            }
            line.startsWith("\$OpList ") -> {
                val nicks = line.substring(8).split("$$").map { it.trim() }.filter { it.isNotEmpty() }
                NmdcEvent.OpList(nicks)
            }
            line.startsWith("\$Quit ") -> NmdcEvent.Quit(line.substring(6).trim())
            line.startsWith("\$UserIP ") -> {
                val entries = line.substring(8).split("$$").mapNotNull { token ->
                    val idx = token.trim().indexOf(' ')
                    if (idx > 0) {
                        token.trim().substring(0, idx) to token.trim().substring(idx + 1).trim()
                    } else null
                }
                NmdcEvent.UserIp(entries)
            }
            line.startsWith("\$MyINFO \$ALL ") -> parseMyInfo(line)?.let { NmdcEvent.MyInfo(it) }
            line.startsWith("\$To: ") -> parsePrivateMessage(line)
            line.startsWith("\$SR ") -> parseSearchResult(line)?.let { NmdcEvent.SearchResponse(it) }
            line.startsWith("\$Search ") -> parseIncomingSearch(line)
            line.startsWith("\$RevConnectToMe ") -> {
                val parts = line.substring(16).trim().split(" ")
                if (parts.size >= 2) NmdcEvent.RevConnectToMe(parts[0], parts[1]) else null
            }
            line.startsWith("\$ConnectToMe ") -> parseConnectToMe(line.substring(13))
            line.startsWith("<") -> {
                val endNick = line.indexOf("> ")
                if (endNick > 1) {
                    val sender = line.substring(1, endNick)
                    val msg = unescapeChatText(line.substring(endNick + 2))
                    if (msg.startsWith("/me ")) {
                        NmdcEvent.ActionChat(sender, msg.substring(4))
                    } else {
                        NmdcEvent.PublicChat(sender, msg)
                    }
                } else {
                    NmdcEvent.StatusMessage(unescapeChatText(line))
                }
            }
            line.startsWith("* ") -> {
                val rest = line.substring(2)
                val firstSpace = rest.indexOf(' ')
                if (firstSpace > 0) {
                    NmdcEvent.ActionChat(
                        sender = rest.substring(0, firstSpace),
                        action = unescapeChatText(rest.substring(firstSpace + 1))
                    )
                } else {
                    NmdcEvent.StatusMessage(unescapeChatText(line))
                }
            }
            line.startsWith("\$") -> null
            else -> NmdcEvent.StatusMessage(unescapeChatText(line))
        }
    }

    internal fun parseMyInfo(line: String): HubUser? {
        val body = line.removePrefix("\$MyINFO \$ALL ")
        val parts = body.split("$")
        if (parts.size < 5) return null

        val nickAndDesc = parts[0]
        val firstSpace = nickAndDesc.indexOf(' ')
        val nick = if (firstSpace > 0) nickAndDesc.substring(0, firstSpace).trim() else nickAndDesc.trim()
        if (nick.isEmpty()) return null

        val rawDesc = if (firstSpace > 0) nickAndDesc.substring(firstSpace + 1) else ""
        val tagStart = rawDesc.lastIndexOf('<')
        val tagEnd = rawDesc.lastIndexOf('>')
        val (desc, tag) = if (tagStart >= 0 && tagEnd > tagStart) {
            rawDesc.substring(0, tagStart).trim() to rawDesc.substring(tagStart, tagEnd + 1)
        } else {
            rawDesc.trim() to ""
        }

        val connField = parts[2]
        val statusByte = if (connField.isNotEmpty()) connField.last().code else 1
        val connSpeed = if (connField.length > 1 && statusByte < 32) {
            connField.dropLast(1).trim()
        } else {
            connField.trim()
        }

        val email = parts[3].trim()
        val shareBytes = parts[4].trim().toLongOrNull() ?: 0L
        val isPassive = tag.contains(",M:P", ignoreCase = true)
        val isAway = (statusByte and 0x02) != 0

        return HubUser(
            nick = nick,
            description = unescapeChatText(desc),
            tag = tag,
            connectionSpeed = connSpeed,
            email = email,
            shareBytes = shareBytes.coerceAtLeast(0L),
            isPassive = isPassive,
            isAway = isAway
        )
    }

    private fun parsePrivateMessage(line: String): NmdcEvent.PrivateMessage? {
        val fromIdx = line.indexOf(" From: ")
        if (fromIdx < 5) return null
        val recipient = line.substring(5, fromIdx).trim()
        val afterFrom = line.substring(fromIdx + 7)
        val dollarIdx = afterFrom.indexOf(" \$")
        if (dollarIdx < 0) return null
        val sender = afterFrom.substring(0, dollarIdx).trim()
        var body = afterFrom.substring(dollarIdx + 2)
        val prefix = "<$sender> "
        if (body.startsWith(prefix)) {
            body = body.removePrefix(prefix)
        }
        return NmdcEvent.PrivateMessage(
            recipient = recipient,
            sender = sender,
            message = unescapeChatText(body)
        )
    }

    internal fun parseSearchResult(line: String): SearchResult? {
        // $SR <nick> <file>\x05<size> <free>/<total>\x05<hubname> (<ip:port>)
        val body = line.removePrefix("\$SR ")
        val firstSpace = body.indexOf(' ')
        if (firstSpace <= 0) return null
        val ownerNick = body.substring(0, firstSpace).trim()
        val rest = body.substring(firstSpace + 1)
        val separator = '\u0005'
        val sections = rest.split(separator)
        if (sections.size < 2) return null

        val filePath = sections[0]
        val metaParts = sections[1].trim().split(' ')
        val isDirectory: Boolean
        val sizeBytes: Long
        val slotsToken: String

        if (sections.size >= 3 && metaParts.size == 1 && metaParts[0].contains('/')) {
            // Directory result: <path>\x05<free>/<total>\x05<hubname>
            isDirectory = true
            sizeBytes = 0L
            slotsToken = metaParts[0]
        } else if (metaParts.size >= 2) {
            isDirectory = false
            sizeBytes = metaParts[0].toLongOrNull() ?: 0L
            slotsToken = metaParts[1]
        } else {
            return null
        }

        val slotNums = slotsToken.split('/')
        val freeSlots = slotNums.getOrNull(0)?.toIntOrNull() ?: 0
        val totalSlots = slotNums.getOrNull(1)?.toIntOrNull() ?: 0

        val hubSection = sections.getOrNull(2)?.trim().orEmpty()
        val tth = when {
            hubSection.startsWith("TTH:") -> hubSection.removePrefix("TTH:").substringBefore(' ').trim()
            else -> Regex("TTH:([A-Z2-7]{39})").find(line)?.groupValues?.getOrNull(1)
        }
        val cleanHubName = hubSection.removePrefix("TTH:").substringBefore(" (").trim()
        val fileName = filePath.substringAfterLast('\\').substringAfterLast('/').ifEmpty { filePath }

        return SearchResult(
            id = idGenerator.getAndIncrement(),
            ownerNick = ownerNick,
            filePath = filePath,
            fileName = fileName,
            sizeBytes = sizeBytes,
            isDirectory = isDirectory,
            freeSlots = freeSlots,
            totalSlots = totalSlots,
            tth = tth?.ifBlank { null },
            hubName = cleanHubName
        )
    }

    private fun parseIncomingSearch(line: String): NmdcEvent.SearchRequest? {
        // $Search <ip:port|Hub:nick> <sizeRestricted>?<isMaxSize>?<size>?<dataType>?<pattern>
        val body = line.removePrefix("\$Search ").trim()
        val space = body.indexOf(' ')
        if (space <= 0) return null
        val target = body.substring(0, space)
        val params = body.substring(space + 1).split('?')
        if (params.size < 5) return null
        val minSize = if (params[0] == "T" && params[1] == "F") params[2].toLongOrNull() ?: 0L else 0L
        val typeCode = params[3].toIntOrNull() ?: 1
        val fileType = SearchFileType.entries.find { it.nmdcCode == typeCode } ?: SearchFileType.ANY
        val pattern = params.drop(4).joinToString("?")
        val terms = if (fileType == SearchFileType.TTH) {
            listOf(pattern.removePrefix("TTH:"))
        } else {
            pattern.split('$').filter { it.isNotBlank() }
        }
        return if (terms.isEmpty()) null else NmdcEvent.SearchRequest(target, minSize, fileType, terms)
    }
}
