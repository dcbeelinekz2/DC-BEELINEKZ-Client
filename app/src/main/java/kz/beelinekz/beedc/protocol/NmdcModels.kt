package kz.beelinekz.beedc.protocol

import java.text.DecimalFormat
import java.util.Locale

enum class HubEncoding(val charsetName: String, val label: String) {
    AUTO("AUTO", "Авто (UTF-8 / CP1251)"),
    CP1251("windows-1251", "Windows-1251"),
    UTF8("UTF-8", "UTF-8")
}

enum class ConnectionMode(val label: String) {
    PASSIVE("Пассивный (P)"),
    ACTIVE("Активный (A)")
}

enum class SearchFileType(val nmdcCode: Int, val label: String) {
    ANY(1, "Все"),
    AUDIO(2, "Аудио"),
    ARCHIVE(3, "Архивы"),
    DOCUMENT(4, "Документы"),
    EXECUTABLE(5, "Программы"),
    IMAGE(6, "Фото"),
    VIDEO(7, "Видео"),
    FOLDER(8, "Папки"),
    TTH(9, "TTH")
}

data class ParsedHubAddress(
    val host: String,
    val port: Int,
    val raw: String,
    val protocol: HubProtocol = HubProtocol.NMDC
) {
    val display: String get() = "$host:$port"
    val dchubUri: String
        get() = when (protocol) {
            HubProtocol.NMDC -> "dchub://$host:$port"
            HubProtocol.NMDCS -> "nmdcs://$host:$port"
            HubProtocol.ADC -> "adc://$host:$port"
            HubProtocol.ADCS -> "adcs://$host:$port"
        }
    val sessionKey: String get() = "${protocol.name}://$host:$port"
}

sealed interface HubConnectionState {
    data object Disconnected : HubConnectionState
    data class Connecting(val address: ParsedHubAddress, val stage: String = "TCP") : HubConnectionState
    data class Connected(
        val address: ParsedHubAddress,
        val hubName: String,
        val hubTopic: String = "",
        val nick: String,
        val encoding: HubEncoding,
        val connectedAtMillis: Long = System.currentTimeMillis(),
        val tlsKeyprint: String = "",
        val keyprintChanged: Boolean = false
    ) : HubConnectionState
    data class Error(val message: String, val address: ParsedHubAddress? = null) : HubConnectionState
}

enum class ChatKind {
    PUBLIC,
    ACTION,
    PRIVATE,
    SYSTEM,
    MOTD
}

data class ChatMessage(
    val id: Long,
    val timestampMillis: Long,
    val sender: String,
    val text: String,
    val kind: ChatKind,
    val peerNick: String? = null,
    val isFromOperator: Boolean = false,
    val isOutgoing: Boolean = false
)

enum class LogDirection {
    IN,
    OUT,
    INFO
}

data class RawLogEntry(
    val id: Long,
    val timestampMillis: Long,
    val direction: LogDirection,
    val line: String
)

data class HubUser(
    val nick: String,
    val description: String = "",
    val tag: String = "",
    val connectionSpeed: String = "",
    val email: String = "",
    val shareBytes: Long = 0L,
    val ip: String = "",
    val isOperator: Boolean = false,
    val isPassive: Boolean = false,
    val isAway: Boolean = false
)

data class SearchResult(
    val id: Long,
    val ownerNick: String,
    val filePath: String,
    val fileName: String,
    val sizeBytes: Long,
    val isDirectory: Boolean,
    val freeSlots: Int,
    val totalSlots: Int,
    val tth: String?,
    val hubName: String,
    val timestampMillis: Long = System.currentTimeMillis()
)

data class HubConnectConfig(
    val address: ParsedHubAddress,
    val hubDisplayName: String,
    val nick: String,
    val description: String,
    val email: String,
    val shareBytes: Long,
    val connectionSpeed: String,
    val connectionMode: ConnectionMode,
    val activeIp: String,
    val activePort: Int,
    val encoding: HubEncoding,
    val password: String = "",
    val keepAlive: Boolean = true,
    val autoReconnect: Boolean = false,
    val allowSelfSignedTls: Boolean = false
)

sealed interface NmdcEvent {
    data class Lock(val lock: String, val pk: String) : NmdcEvent
    data class Supports(val features: List<String>) : NmdcEvent
    data class HubName(val name: String) : NmdcEvent
    data class HubTopic(val topic: String) : NmdcEvent
    data class Hello(val nick: String) : NmdcEvent
    data object GetPass : NmdcEvent
    data object BadPass : NmdcEvent
    data object ValidateDenied : NmdcEvent
    data object LogedIn : NmdcEvent
    data class ForceMove(val target: String) : NmdcEvent
    data class NickList(val nicks: List<String>) : NmdcEvent
    data class OpList(val nicks: List<String>) : NmdcEvent
    data class Quit(val nick: String) : NmdcEvent
    data class UserIp(val entries: List<Pair<String, String>>) : NmdcEvent
    data class MyInfo(val user: HubUser) : NmdcEvent
    data class PublicChat(val sender: String, val message: String) : NmdcEvent
    data class ActionChat(val sender: String, val action: String) : NmdcEvent
    data class PrivateMessage(val recipient: String, val sender: String, val message: String) : NmdcEvent
    data class SearchResponse(val result: SearchResult) : NmdcEvent
    data class SearchRequest(
        val target: String,
        val minSizeBytes: Long,
        val fileType: SearchFileType,
        val terms: List<String>
    ) : NmdcEvent
    data class RevConnectToMe(val remoteNick: String, val targetNick: String) : NmdcEvent
    data class ConnectToMe(
val targetNick: String, val ip: String, val port: Int,
        val natRole: String = "",
        val senderNick: String = ""
    ) : NmdcEvent
    data class StatusMessage(val text: String) : NmdcEvent
}

object NmdcFormatters {
    private val sizeDf = DecimalFormat("0.##")

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 Б"
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        val tb = gb * 1024.0
        return when {
            bytes >= tb -> "${sizeDf.format(bytes / tb)} ТБ"
            bytes >= gb -> "${sizeDf.format(bytes / gb)} ГБ"
            bytes >= mb -> "${sizeDf.format(bytes / mb)} МБ"
            bytes >= kb -> "${sizeDf.format(bytes / kb)} КБ"
            else -> "$bytes Б"
        }
    }

    fun formatTime(millis: Long): String {
        val cal = java.util.Calendar.getInstance()
        cal.timeInMillis = millis
        return String.format(
            Locale.ROOT,
            "%02d:%02d:%02d",
            cal.get(java.util.Calendar.HOUR_OF_DAY),
            cal.get(java.util.Calendar.MINUTE),
            cal.get(java.util.Calendar.SECOND)
        )
    }

    fun formatShortTime(millis: Long): String {
        val cal = java.util.Calendar.getInstance()
        cal.timeInMillis = millis
        return String.format(
            Locale.ROOT,
            "%02d:%02d",
            cal.get(java.util.Calendar.HOUR_OF_DAY),
            cal.get(java.util.Calendar.MINUTE)
        )
    }

    fun buildMagnetLink(tth: String, sizeBytes: Long, fileName: String): String {
        val encodedName = fileName.trim().replace(" ", "+")
        return "magnet:?xt=urn:tree:tiger:$tth&xl=$sizeBytes&dn=$encodedName"
    }
}
