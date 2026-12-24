package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertTrue("Expected non-blank app_name", appName.isNotBlank())
  }

  @Test
  fun `file list parser decodes nested bzip2 tree and searches recursively`() {
    val cfg = com.example.data.local.FakeShareConfig(
      enabled = true,
      sizeGb = 25L,
      fileCount = 6,
      folderName = "BeeArchive"
    )
    val entries = com.example.data.local.ShareCatalog.generateVirtualEntries(cfg)
    val xml = com.example.data.local.ShareCatalog.buildFilesXml(entries)
    val bz2 = com.example.data.local.ShareCatalog.compressBzip2(xml.toByteArray(Charsets.UTF_8))

    val parsed = com.example.data.local.FileListParser.parseBytes(
      bytes = bz2,
      isBz2 = true,
      title = "Demo",
      peerNick = "PeerKZ"
    )
    org.junit.Assert.assertEquals(6, parsed.root.totalFilesCount)
    val videoDir = parsed.root.findDirectory("BeeArchive/Video")
    org.junit.Assert.assertNotNull(videoDir)
    assertTrue(videoDir!!.files.isNotEmpty())
    val matches = parsed.root.searchAll("Video_item_0001")
    org.junit.Assert.assertEquals(1, matches.size)
  }

  @Test
  fun `public hub list loader parses xml hubs with nmdcs and adcs`() {
    val xml = """
      <?xml version="1.0" encoding="utf-8"?>
      <Hublist Name="Demo">
        <Hubs>
          <Hub Name="Almaty TLS" Address="nmdcs://almaty.hub.kz:411" Description="KZ local" Users="120" Shared="549755813888" Country="KZ" />
          <Hub Name="Global ADCS" Server="adcs://world.hub:2781" Description="Secure ADC" Users="340" Shared="1099511627776" Country="EU" />
        </Hubs>
      </Hublist>
    """.trimIndent()
    val hubs = com.example.data.local.PublicHubListLoader.parseXml(xml)
    org.junit.Assert.assertEquals(2, hubs.size)
    org.junit.Assert.assertEquals(com.example.protocol.HubProtocol.NMDCS, hubs[0].protocol)
    org.junit.Assert.assertEquals(120, hubs[0].users)
    org.junit.Assert.assertEquals("KZ", hubs[0].country)
    org.junit.Assert.assertEquals(com.example.protocol.HubProtocol.ADCS, hubs[1].protocol)
  }

  @Test
  fun `transferManager completes NMDC C2C download when peer sends Direction before Key`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val payload = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)
    val server = java.net.ServerSocket(0)
    val port = server.localPort
    val receivedCommands = mutableListOf<String>()

    val peerThread = Thread {
      server.accept().use { sock ->
        val input = sock.getInputStream()
        val output = sock.getOutputStream()
        fun readPipe(): String? {
          val baos = java.io.ByteArrayOutputStream()
          while (true) {
            val b = input.read()
            if (b == -1) return null
            if (b == '|'.code) return baos.toString("ISO-8859-1")
            baos.write(b)
          }
        }
        val myNick = readPipe()
        val lock = readPipe()
        if (myNick != null && lock != null) {
          receivedCommands.add(myNick)
          receivedCommands.add(lock)
          output.write("\$MyNick dell|".toByteArray(Charsets.UTF_8))
          output.write("\$Lock EXTENDEDPROTOCOLABCABCABCABCABCABC Pk=FlylinkDC++|".toByteArray(Charsets.UTF_8))
          output.write("\$Supports MiniSlots XmlBZList ADCGet TTHL TTHF|".toByteArray(Charsets.UTF_8))
          output.write("\$Direction Upload 12345|".toByteArray(Charsets.UTF_8))
          val keyBytes = byteArrayOf(0xF1.toByte(), 0x41, 0x30, 0x30)
          output.write("\$Key ".toByteArray(Charsets.ISO_8859_1))
          output.write(keyBytes)
          output.write("|".toByteArray(Charsets.ISO_8859_1))
          output.flush()

          // Client should now reply with $Supports/$Direction/$Key and then $ADCGET
          while (true) {
            val cmd = readPipe() ?: break
            receivedCommands.add(cmd)
            if (cmd.startsWith("\$ADCGET ")) {
              output.write("\$ADCSND file files.xml.bz2 0 ${payload.size}|".toByteArray(Charsets.UTF_8))
              output.write(payload)
              output.flush()
              break
            }
          }
        }
      }
      server.close()
    }
    peerThread.start()

    val manager = com.example.protocol.TransferManager(context)
    val item = manager.enqueueFileList("NMDC://127.0.0.1:$port", "dell")
    manager.startC2cDownload(item.id, "BeeKZ_User", "127.0.0.1", port, isAdc = false)

    val deadline = System.currentTimeMillis() + 5_000L
    while (System.currentTimeMillis() < deadline) {
      val current = manager.items.value.firstOrNull { it.id == item.id }
      if (current?.status == com.example.protocol.TransferStatus.COMPLETED ||
        current?.status == com.example.protocol.TransferStatus.FAILED
      ) {
        break
      }
      Thread.sleep(40)
    }

    peerThread.join(3000)
    val finalItem = manager.items.value.first { it.id == item.id }
    org.junit.Assert.assertNull(finalItem.errorMessage)
    org.junit.Assert.assertEquals(com.example.protocol.TransferStatus.COMPLETED, finalItem.status)
    org.junit.Assert.assertEquals(payload.size.toLong(), finalItem.downloadedBytes)
    assertTrue(receivedCommands.any { it.startsWith("\$ADCGET file files.xml.bz2") })
  }
}
