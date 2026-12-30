package kz.beelinekz.beedc

import kz.beelinekz.beedc.protocol.NmdcEscape
import kz.beelinekz.beedc.protocol.PeerExpectation
import kz.beelinekz.beedc.protocol.PeerServer
import kz.beelinekz.beedc.protocol.TigerTree
import kz.beelinekz.beedc.protocol.TransferItem
import kz.beelinekz.beedc.protocol.TransferManager
import kz.beelinekz.beedc.protocol.TransferStatus
import kz.beelinekz.beedc.protocol.Upload
import kz.beelinekz.beedc.protocol.UploadSource
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread
import kotlin.random.Random

/** Two real clients talking to each other over loopback. */
class PeerTransferTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val payload = Random(7).nextBytes(300_000)
    private val tth = TigerTree.hash(payload.inputStream())
    private val path = "My Share/Фильм, часть 1.bin"
    private val servers = mutableListOf<PeerServer>()

    private val uploads = object : UploadSource {
        override fun find(identifier: String): Upload? =
            if (identifier == "TTH/$tth" || identifier.trimStart('/') == path) {
                Upload("file", payload.size.toLong(), isFileList = false) { payload.inputStream() }
            } else null
    }
    private val nothing = object : UploadSource {
        override fun find(identifier: String): Upload? = null
    }

    @After
    fun tearDown() = servers.forEach { it.stop() }

    @Test
    fun tigerTreeMatchesPublishedVectors() {
        fun hash(size: Int) = TigerTree.hash(ByteArray(size) { 'A'.code.toByte() }.inputStream())
        assertEquals("LWPNACQDBZRYXW3VHJVCJ64QBZNGHOHHHZWCLNQ", hash(0))
        assertEquals("L66Q4YVNAFWVS23X2HJIRA5ZJ7WXR3F26RSASFA", hash(1024))
        assertEquals("PZMRYHGY6LTBEH63ZWAHDORHSYTLO4LEFUIKHWY", hash(1025))
    }

    @Test
    fun nmdcEscapingRoundTrips() {
        val name = "a b\\c d"
        assertEquals(listOf("x", name), NmdcEscape.split("x " + NmdcEscape.escape(name)))
    }

    @Test
    fun nmdcDownloaderListens() = downloaderListens(isAdc = false)

    @Test
    fun nmdcDownloaderConnects() = downloaderConnects(isAdc = false)

    @Test
    fun adcDownloaderListens() = downloaderListens(isAdc = true)

    @Test
    fun adcDownloaderConnects() = downloaderConnects(isAdc = true)

    @Test
    fun resumesPartialFile() {
        val dir = folder.newFolder()
        val manager = TransferManager(dir)
        val item = enqueue(manager, tth)
        // First attempt: the connection drops after 100 000 bytes.
        manager.claim(HUB, "seeder")!!.let { claim ->
            runCatching { claim.receive(payload.copyOf(100_000).inputStream(), payload.size.toLong()) }
                .onFailure { claim.fail(it.message.orEmpty(), retryable = true) }
        }
        assertEquals(100_000L, manager.items.value.single().downloadedBytes)

        // The queue survives a restart and the second attempt continues from the offset.
        val restored = TransferManager(dir)
        val claim = restored.claim(HUB, "seeder")!!
        assertEquals(100_000L, claim.offset)
        claim.receive(payload.copyOfRange(100_000, payload.size).inputStream(), payload.size - 100_000L)
        assertComplete(await(restored, item.id))
    }

    @Test
    fun rejectsCorruptedData() {
        val manager = TransferManager(folder.newFolder())
        enqueue(manager, tth)
        val claim = manager.claim(HUB, "seeder")!!
        val corrupted = payload.copyOf().also { it[5] = (it[5] + 1).toByte() }
        val error = runCatching { claim.receive(corrupted.inputStream(), corrupted.size.toLong()) }.exceptionOrNull()
        assertEquals("TTH не совпал: файл повреждён", error?.message)
    }

    @Test
    fun nmdcNatRoles() = natRoles(isAdc = false)

    @Test
    fun adcNatRoles() = natRoles(isAdc = true)

    /**
     * After NAT traversal neither side is a server: one speaks first and the other
     * waits. The hole punching itself needs real NATs and is not covered here.
     */
    private fun natRoles(isAdc: Boolean) {
        val manager = TransferManager(folder.newFolder())
        val item = enqueue(manager, tth)
        val downloader = server(manager, nothing)
        val uploader = server(TransferManager(folder.newFolder()), uploads)
        val token = if (isAdc) "tok789" else ""

        ServerSocket(0).use { listener ->
            val near = Socket("127.0.0.1", listener.localPort)
            val far = listener.accept()
            val speaker = thread {
                near.use {
                    runCatching {
                        downloader.run(it, PeerExpectation(HUB, "seeder", "leecher", "LCID", token), isAdc, speakFirst = true)
                    }
                }
            }
            val waiter = thread {
                far.use {
                    runCatching {
                        uploader.run(it, PeerExpectation(HUB, "leecher", "seeder", "SCID", token), isAdc, speakFirst = false)
                    }
                }
            }
            assertComplete(await(manager, item.id))
            near.close()
            far.close()
            speaker.join(2_000)
            waiter.join(2_000)
        }
    }

    private fun downloaderListens(isAdc: Boolean) {
        val manager = TransferManager(folder.newFolder())
        val item = enqueue(manager, tth)
        val downloader = server(manager, nothing)
        val uploader = server(TransferManager(folder.newFolder()), uploads)
        val port = freePort()
        downloader.start(port)

        val token = if (isAdc) "tok123" else ""
        downloader.expect(PeerExpectation(HUB, "seeder", "leecher", "LCID", token))
        uploader.connect("127.0.0.1", port, PeerExpectation(HUB, "leecher", "seeder", "SCID", token), isAdc)

        assertComplete(await(manager, item.id))
    }

    private fun downloaderConnects(isAdc: Boolean) {
        val manager = TransferManager(folder.newFolder())
        // Without a TTH the request uses the path, which contains spaces.
        val item = enqueue(manager, null)
        val downloader = server(manager, nothing)
        val uploader = server(TransferManager(folder.newFolder()), uploads)
        val port = freePort()
        uploader.start(port)

        val token = if (isAdc) "tok456" else ""
        uploader.expect(PeerExpectation(HUB, "leecher", "seeder", "SCID", token))
        downloader.connect("127.0.0.1", port, PeerExpectation(HUB, "seeder", "leecher", "LCID", token), isAdc)

        assertComplete(await(manager, item.id))
    }

    private fun enqueue(manager: TransferManager, tth: String?) =
        manager.enqueueFile(HUB, "seeder", "movie.bin", path, tth, payload.size.toLong())

    private fun server(manager: TransferManager, source: UploadSource) =
        PeerServer(manager, source).also { servers.add(it) }

    private fun freePort(): Int = ServerSocket(0).use { it.localPort }

    private fun await(manager: TransferManager, id: Long): TransferItem {
        val deadline = System.currentTimeMillis() + 20_000L
        while (true) {
            val item = manager.items.value.first { it.id == id }
            val done = item.status == TransferStatus.COMPLETED || item.status == TransferStatus.FAILED
            if (done || item.errorMessage != null || System.currentTimeMillis() > deadline) return item
            Thread.sleep(20)
        }
    }

    private fun assertComplete(item: TransferItem) {
        assertEquals(item.errorMessage, TransferStatus.COMPLETED, item.status)
        assertArrayEquals(payload, File(item.localPath!!).readBytes())
    }

    private companion object {
        const val HUB = "nmdc://test"
    }
}
