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
}
