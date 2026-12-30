package kz.beelinekz.beedc.data.local

import android.util.Xml
import kz.beelinekz.beedc.protocol.HubEncoding
import kz.beelinekz.beedc.protocol.NmdcProtocol
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader

/**
 * Safe Favorites.xml (FlylinkDC++/ApexDC++) and JSON import/export for favorite hubs.
 */
object HubImportExport {

    fun exportToJson(hubs: List<FavoriteHubEntity>): String {
        val array = JSONArray()
        hubs.forEach { hub ->
            array.put(
                JSONObject().apply {
                    put("name", hub.name)
                    put("address", hub.address)
                    put("city", hub.city)
                    put("description", hub.description)
                    put("encoding", hub.encodingName)
                    put("nickOverride", hub.nickOverride)
                }
            )
        }
        return JSONObject().apply {
            put("app", "BeeDC")
            put("version", 1)
            put("hubs", array)
        }.toString(2)
    }

    fun exportToFavoritesXml(hubs: List<FavoriteHubEntity>): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"utf-8\" standalone=\"yes\"?>\n")
        sb.append("<Favorites>\n\t<Hubs>\n")
        hubs.forEach { hub ->
            val enc = when (hub.encoding) {
                HubEncoding.CP1251 -> "Russian_Russia.1251"
                HubEncoding.UTF8 -> "UTF-8"
                HubEncoding.AUTO -> ""
            }
            sb.append("\t\t<Hub Name=\"${xmlAttr(hub.name)}\"")
            sb.append(" Server=\"${xmlAttr(hub.address)}\"")
            sb.append(" Description=\"${xmlAttr(hub.description)}\"")
            sb.append(" Nick=\"${xmlAttr(hub.nickOverride)}\"")
            sb.append(" Group=\"${xmlAttr(hub.city)}\"")
            if (enc.isNotEmpty()) sb.append(" Encoding=\"${xmlAttr(enc)}\"")
            sb.append(" />\n")
        }
        sb.append("\t</Hubs>\n</Favorites>\n")
        return sb.toString()
    }

    fun importFromText(rawContent: String): List<FavoriteHubEntity> {
        val trimmed = rawContent.trim()
        if (trimmed.isEmpty()) return emptyList()
        return when {
            trimmed.startsWith("{") || trimmed.startsWith("[") -> importFromJson(trimmed)
            trimmed.startsWith("<") -> importFromFavoritesXml(trimmed)
            else -> emptyList()
        }
    }

    internal fun importFromJson(rawJson: String): List<FavoriteHubEntity> {
        val array = if (rawJson.trimStart().startsWith("{")) {
            JSONObject(rawJson).optJSONArray("hubs") ?: return emptyList()
        } else {
            JSONArray(rawJson)
        }
        val result = mutableListOf<FavoriteHubEntity>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val server = obj.optString("address").trim()
            val parsed = NmdcProtocol.parseHubAddress(server) ?: continue
            val encName = obj.optString("encoding").ifBlank { HubEncoding.AUTO.name }
            val safeEnc = runCatching { HubEncoding.valueOf(encName) }.getOrDefault(HubEncoding.AUTO)
            result.add(
                FavoriteHubEntity(
                    name = obj.optString("name").trim().ifEmpty { parsed.display },
                    address = parsed.dchubUri,
                    city = obj.optString("city").trim().ifEmpty { "Другой" },
                    description = obj.optString("description").trim(),
                    encodingName = safeEnc.name,
                    nickOverride = obj.optString("nickOverride").trim()
                )
            )
        }
        return result
    }

    internal fun importFromFavoritesXml(rawXml: String): List<FavoriteHubEntity> {
        val parser = Xml.newPullParser()
        // Harden against XXE / entity expansion
        runCatching { parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false) }
        runCatching { parser.setFeature(XmlPullParser.FEATURE_VALIDATION, false) }
        runCatching { parser.setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { parser.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        parser.setInput(StringReader(rawXml))

        val result = mutableListOf<FavoriteHubEntity>()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && parser.name.equals("Hub", ignoreCase = true)) {
                val server = parser.getAttributeValue(null, "Server")?.trim().orEmpty()
                val parsed = NmdcProtocol.parseHubAddress(server)
                if (parsed != null) {
                    val name = parser.getAttributeValue(null, "Name")?.trim().orEmpty()
                    val desc = parser.getAttributeValue(null, "Description")?.trim().orEmpty()
                    val nick = parser.getAttributeValue(null, "Nick")?.trim().orEmpty()
                    val group = parser.getAttributeValue(null, "Group")?.trim().orEmpty()
                    val encRaw = parser.getAttributeValue(null, "Encoding")?.trim().orEmpty()
                    val encoding = when {
                        encRaw.contains("1251", ignoreCase = true) -> HubEncoding.CP1251
                        encRaw.contains("utf", ignoreCase = true) -> HubEncoding.UTF8
                        else -> HubEncoding.AUTO
                    }
                    result.add(
                        FavoriteHubEntity(
                            name = name.ifEmpty { parsed.display },
                            address = parsed.dchubUri,
                            city = group.ifEmpty { "Другой" },
                            description = desc,
                            encodingName = encoding.name,
                            nickOverride = nick
                        )
                    )
                }
            }
            event = parser.next()
        }
        return result
    }

    private fun xmlAttr(raw: String): String = raw
        .replace("&", "&amp;")
        .replace("\"", "&quot;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
}
