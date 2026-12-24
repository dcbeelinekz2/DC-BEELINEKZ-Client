package com.example

import com.example.protocol.AdcProtocol
import com.example.protocol.ConnectionMode
import com.example.protocol.HubProtocol
import com.example.protocol.NmdcEvent
import com.example.protocol.NmdcFormatters
import com.example.protocol.NmdcProtocol
import com.example.protocol.SearchFileType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset

class NmdcProtocolTest {

    @Test
    fun parseHubAddress_supportsNmdcAdcAdcsSchemes() {
        val nmdc = NmdcProtocol.parseHubAddress("dchub://hub.local:1411")
        assertNotNull(nmdc)
        assertEquals("hub.local", nmdc?.host)
        assertEquals(1411, nmdc?.port)
        assertEquals(HubProtocol.NMDC, nmdc?.protocol)

        val adc = NmdcProtocol.parseHubAddress("adc://hub.kz")
        assertNotNull(adc)
        assertEquals(2780, adc?.port)
        assertEquals(HubProtocol.ADC, adc?.protocol)

        val adcs = NmdcProtocol.parseHubAddress("adcs://secure.hub.kz:2782")
        assertNotNull(adcs)
        assertEquals(2782, adcs?.port)
        assertEquals(HubProtocol.ADCS, adcs?.protocol)

        val nmdcs = NmdcProtocol.parseHubAddress("nmdcs://tls.hub.kz")
        assertNotNull(nmdcs)
        assertEquals(411, nmdcs?.port)
        assertEquals(HubProtocol.NMDCS, nmdcs?.protocol)
        assertTrue(nmdcs!!.protocol.isTls())
        assertTrue(nmdcs.protocol.isNmdcFamily())
        assertEquals("nmdcs://tls.hub.kz:411", nmdcs.dchubUri)

        val bare = NmdcProtocol.parseHubAddress("192.168.1.50")
        assertNotNull(bare)
        assertEquals("192.168.1.50", bare?.host)
        assertEquals(411, bare?.port)

        assertNull(NmdcProtocol.parseHubAddress("http://example.com"))
        assertNull(NmdcProtocol.parseHubAddress("invalid host:99999"))
        assertNull(NmdcProtocol.parseHubAddress(""))
    }

    @Test
    fun lockToKey_producesEscapedChallengeResponse() {
        val key = NmdcProtocol.lockToKey("EXTENDEDPROTOCOLABCABCABCABCABCABC")
        assertTrue(key.isNotEmpty())
        assertTrue(!key.contains("|"))
    }

    @Test
    fun parseMyInfo_extractsTagSpeedEmailAndShare() {
        val line = "\$MyINFO \$ALL AlmatyPeer KZ Local<FlylinkDC++ V:r504,M:A,H:1/0/0,S:4>\$ \$100\u0001\$user@kz.local\$10737418240\$"
        val event = NmdcProtocol.parseLine(line) as? NmdcEvent.MyInfo
        assertNotNull(event)
        val user = event!!.user
        assertEquals("AlmatyPeer", user.nick)
        assertEquals("KZ Local", user.description)
        assertEquals("<FlylinkDC++ V:r504,M:A,H:1/0/0,S:4>", user.tag)
        assertEquals("user@kz.local", user.email)
        assertEquals(10737418240L, user.shareBytes)
        assertEquals(false, user.isPassive)
    }

    @Test
    fun parseSearchResult_extractsFileSizeSlotsAndTth() {
        val tth = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567ABCDEFG"
        val line = "\$SR AstanaUser Movies\\Classic.mkv\u00051500000000 2/4\u0005TTH:$tth (10.0.0.1:411)"
        val event = NmdcProtocol.parseLine(line) as? NmdcEvent.SearchResponse
        assertNotNull(event)
        val sr = event!!.result
        assertEquals("AstanaUser", sr.ownerNick)
        assertEquals("Classic.mkv", sr.fileName)
        assertEquals(1500000000L, sr.sizeBytes)
        assertEquals(2, sr.freeSlots)
        assertEquals(4, sr.totalSlots)
        assertEquals(tth, sr.tth)
        assertEquals(false, sr.isDirectory)
    }

    @Test
    fun parsePrivateMessage_unescapesProtocolChars() {
        val line = "\$To: BeeKZ_User From: OpAlmaty \$<OpAlmaty> Привет&#124;проверка &#36;100"
        val event = NmdcProtocol.parseLine(line) as? NmdcEvent.PrivateMessage
        assertNotNull(event)
        assertEquals("OpAlmaty", event!!.sender)
        assertEquals("Привет|проверка \$100", event.message)
    }

    @Test
    fun buildSearch_formatsPassiveAndTthCommands() {
        val passive = NmdcProtocol.buildSearch(
            query = "Almaty video",
            fileType = SearchFileType.VIDEO,
            minSizeBytes = 1048576L,
            mode = ConnectionMode.PASSIVE,
            myNick = "BeeKZ",
            activeIp = "",
            activePort = 1412
        )
        assertEquals("\$Search Hub:BeeKZ T?F?1048576?7?Almaty\$video|", passive)

        val magnet = NmdcFormatters.buildMagnetLink("ABC123", 42L, "Demo File.mkv")
        assertTrue(magnet.startsWith("magnet:?xt=urn:tree:tiger:ABC123&xl=42&dn=Demo+File.mkv"))
    }

    @Test
    fun adcProtocol_escapingAndParsing() {
        val escaped = AdcProtocol.escapeField("Привет мир\n\\test")
        assertEquals("Привет\\sмир\\n\\\\test", escaped)
        assertEquals("Привет мир\n\\test", AdcProtocol.unescapeField(escaped))

        val (pid, cid) = AdcProtocol.generatePidAndCid("BeeKZ@hub.kz")
        assertEquals(39, pid.length)
        assertEquals(39, cid.length)

        val binf = AdcProtocol.parseLine("BINF ABCD NIAstana_Op SS5368709120 CT4 DEBeeDC\\sKZ") as? AdcProtocol.AdcEvent.UserInfo
        assertNotNull(binf)
        assertEquals("ABCD", binf!!.sid)
        assertEquals("Astana_Op", binf.fields["NI"])
        assertEquals("5368709120", binf.fields["SS"])

        val bmsg = AdcProtocol.parseLine("BMSG ABCD Привет\\sхаб") as? AdcProtocol.AdcEvent.PublicMessage
        assertNotNull(bmsg)
        assertEquals("Привет хаб", bmsg!!.text)
    }

    @Test
    fun autoDecode_detectsUtf8AndFallsBackToCp1251() {
        val sample = "Локальный хаб Алматы"
        val utfBytes = sample.toByteArray(Charsets.UTF_8)
        val cp1251Bytes = sample.toByteArray(Charset.forName("windows-1251"))

        assertEquals(sample, AdcProtocol.decodeAutoBytes(utfBytes))
        assertEquals(sample, AdcProtocol.decodeAutoBytes(cp1251Bytes))
    }

    @Test
    fun shareCatalog_generatesVirtualEntriesXmlAndValidBzip2() {
        val cfg = com.example.data.local.FakeShareConfig(
            enabled = true,
            sizeGb = 10L,
            fileCount = 5,
            folderName = "TestArchive"
        )
        val entries = com.example.data.local.ShareCatalog.generateVirtualEntries(cfg)
        assertEquals(5, entries.size)
        assertEquals(10L * 1024L * 1024L * 1024L, entries.sumOf { it.sizeBytes })
        assertTrue(entries.all { it.isVirtual && it.relativePath.startsWith("TestArchive/") })

        val xml = com.example.data.local.ShareCatalog.buildFilesXml(entries)
        assertTrue(xml.contains("<FileListing"))
        assertTrue(xml.contains("<Directory Name=\"TestArchive\">"))
        assertTrue(xml.contains("\t\t<Directory Name=\"Video\">"))
        assertTrue(xml.contains("\t\t\t<File Name=\"Video_item_0001.mkv\""))

        val bz2 = com.example.data.local.ShareCatalog.compressBzip2(xml.toByteArray(Charsets.UTF_8))
        assertTrue(bz2.size > 4)
        // BZip2 stream magic header: "BZh"
        assertEquals('B'.code.toByte(), bz2[0])
        assertEquals('Z'.code.toByte(), bz2[1])
        assertEquals('h'.code.toByte(), bz2[2])
    }

    @Test
    fun nmdcAndAdc_parseIncomingSearchAndCtmCommands() {
        val searchReq = NmdcProtocol.parseLine("\$Search Hub:Peer1 T?F?1024?7?Almaty\$hd") as? NmdcEvent.SearchRequest
        assertNotNull(searchReq)
        assertEquals("Hub:Peer1", searchReq!!.target)
        assertEquals(1024L, searchReq.minSizeBytes)
        assertEquals(SearchFileType.VIDEO, searchReq.fileType)
        assertEquals(listOf("Almaty", "hd"), searchReq.terms)

        val sr = NmdcProtocol.buildSearchResult("BeeDC", "KZ/Clip.mkv", 555L, 2, 2, "TTH123", "Almaty", "Peer1")
        assertTrue(sr.startsWith("\$SR BeeDC KZ\\Clip.mkv"))

        val ctm = AdcProtocol.parseLine("DCTM AAAA BBBB ADCS/0.10 1412 TOK9") as? AdcProtocol.AdcEvent.ConnectToMe
        assertNotNull(ctm)
        assertEquals("AAAA", ctm!!.fromSid)
        assertEquals(1412, ctm.port)
        assertEquals("ADCS/0.10", ctm.proto)

        val rcm = AdcProtocol.parseLine("DRCM AAAA BBBB ADC/1.0 TOK7") as? AdcProtocol.AdcEvent.RevConnectToMe
        assertNotNull(rcm)
        assertEquals("TOK7", rcm!!.token)
    }

    @Test
    fun bbCodeParser_handlesFormattingColorsUrlsAndUnclosedTags() {
        val raw = com.example.util.BbCodeParser.parseToRawSpans(
            input = "[b][color=#FFC800]Админ[/color][/b] [i]тест[/i] [url=dchub://hub.kz:411]Хаб[/url] [b]незакрыто",
            linkColor = androidx.compose.ui.graphics.Color.Yellow
        )
        val text = raw.annotated.text
        assertEquals("Админ тест Хаб незакрыто", text)
        assertTrue(raw.annotated.spanStyles.any { it.item.fontWeight == androidx.compose.ui.text.font.FontWeight.Bold })
        assertTrue(raw.annotated.spanStyles.any { it.item.fontStyle == androidx.compose.ui.text.font.FontStyle.Italic })
        assertTrue(raw.annotated.spanStyles.any { it.item.color == androidx.compose.ui.graphics.Color(0xFFFFC800L) })
        assertEquals(1, raw.links.size)
        assertEquals("dchub://hub.kz:411", raw.links.first().url)
    }

    @Test
    fun debugLog_capturesLevelsAndExportsReport() {
        com.example.util.AppDebugLog.clear()
        com.example.util.AppDebugLog.isDebugEnabled = false
        com.example.util.AppDebugLog.info("Test", "ignored info")
        com.example.util.AppDebugLog.warn("Test", "visible warning")
        val root = java.io.IOException("socket reset")
        val wrap = IllegalStateException("transfer failed", root)
        val ctx = mapOf("peer" to "AstanaPeer", "hub" to "dchub://hub.kz")
        com.example.util.AppDebugLog.error("Transfer", "visible error", wrap, context = ctx)
        com.example.util.AppDebugLog.error("Transfer", "visible error", wrap, context = ctx)

        val entries = com.example.util.AppDebugLog.entries.value
        assertEquals(2, entries.size)
        val errEntry = entries.first { it.isErrorOrCrash }
        assertEquals(2, errEntry.occurrences)
        assertTrue(errEntry.causeChain.any { it.contains("socket reset") })
        assertEquals("AstanaPeer", errEntry.context["peer"])

        val errorsOnly = com.example.util.AppDebugLog.exportText(errorsOnly = true)
        assertTrue(errorsOnly.contains("Error Summary"))
        assertTrue(errorsOnly.contains("[x2]"))
        assertTrue(errorsOnly.contains("peer=AstanaPeer"))
        assertTrue(!errorsOnly.contains("visible warning"))

        val full = com.example.util.AppDebugLog.exportText(errorsOnly = false)
        assertTrue(full.contains("visible warning"))
        assertTrue(full.contains("visible error"))
        com.example.util.AppDebugLog.clear()
    }

    @Test
    fun updateChecker_normalizesSlugsAndComparesVersions() {
        assertEquals("Rafa/BeeDC", com.example.util.UpdateChecker.normalizeRepoSlug("https://github.com/Rafa/BeeDC.git"))
        assertEquals("Rafa/BeeDC", com.example.util.UpdateChecker.normalizeRepoSlug("Rafa/BeeDC"))
        assertNull(com.example.util.UpdateChecker.normalizeRepoSlug("not valid/repo/extra"))
        assertTrue(com.example.util.UpdateChecker.isVersionNewer("1.0", "v1.1.0"))
        assertTrue(com.example.util.UpdateChecker.isVersionNewer("1.0", "2.0"))
        assertTrue(!com.example.util.UpdateChecker.isVersionNewer("1.2.0", "v1.2"))
    }

    @Test
    fun hubClient_detectsPrivateLanHostsAccurately() {
        assertTrue(com.example.protocol.HubClient.isPrivateLanHost("192.168.1.33"))
        assertTrue(com.example.protocol.HubClient.isPrivateLanHost("10.0.0.5"))
        assertTrue(com.example.protocol.HubClient.isPrivateLanHost("172.16.0.1"))
        assertTrue(com.example.protocol.HubClient.isPrivateLanHost("172.31.255.254"))
        assertTrue(com.example.protocol.HubClient.isPrivateLanHost("127.0.0.1"))
        assertTrue(com.example.protocol.HubClient.isPrivateLanHost("localhost"))
        assertTrue(com.example.protocol.HubClient.isPrivateLanHost("hub.local"))
        assertTrue(!com.example.protocol.HubClient.isPrivateLanHost("176.251.104.18"))
        assertTrue(!com.example.protocol.HubClient.isPrivateLanHost("172.15.255.255"))
        assertTrue(!com.example.protocol.HubClient.isPrivateLanHost("172.32.0.1"))
        assertTrue(!com.example.protocol.HubClient.isPrivateLanHost("hawaj.ddns.net"))
        assertTrue(!com.example.protocol.HubClient.isPrivateLanHost("dc.example.com"))
    }
}
