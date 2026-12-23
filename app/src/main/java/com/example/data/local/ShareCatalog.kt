package com.example.data.local

import android.content.Context
import com.example.protocol.AdcProtocol
import com.example.protocol.SearchFileType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

data class SharedFileEntry(
    val name: String,
    val relativePath: String,
    val sizeBytes: Long,
    val contentUri: String = "",
    val tth: String = "",
    val isVirtual: Boolean = false
)

data class FakeShareConfig(
    val enabled: Boolean = false,
    val sizeGb: Long = 100L,
    val fileCount: Int = 120,
    val folderName: String = "KZ_Archive"
)

data class ShareCatalogSnapshot(
    val realFiles: List<SharedFileEntry> = emptyList(),
    val fakeConfig: FakeShareConfig = FakeShareConfig(),
    val fileListXmlBytes: Int = 0,
    val fileListBz2Bytes: Int = 0,
    val updatedAtMillis: Long = 0L
) {
    val effectiveTotalBytes: Long
        get() = realFiles.sumOf { it.sizeBytes } +
            if (fakeConfig.enabled) fakeConfig.sizeGb.coerceAtLeast(0L) * BYTES_PER_GB else 0L

    val effectiveFileCount: Int
        get() = realFiles.size + if (fakeConfig.enabled) fakeConfig.fileCount.coerceIn(0, MAX_VIRTUAL_FILES) else 0

    companion object {
        const val BYTES_PER_GB = 1024L * 1024L * 1024L
        const val MAX_VIRTUAL_FILES = 5000
    }
}

/**
 * Holds real SAF-indexed files and optional user-configured virtual (fake) share entries.
 * Generates genuine DC++ `files.xml` and BZip2-compressed `files.xml.bz2` lists and answers search queries.
 */
class ShareCatalog(private val context: Context) {
    private val cacheDir = File(context.applicationContext.filesDir, "share").apply { mkdirs() }
    private val indexJsonFile = File(cacheDir, "share_index.json")
    val fileListXmlFile = File(cacheDir, "files.xml")
    val fileListBz2File = File(cacheDir, "files.xml.bz2")

    private val _snapshot = MutableStateFlow(ShareCatalogSnapshot())
    val snapshot: StateFlow<ShareCatalogSnapshot> = _snapshot.asStateFlow()

    @Volatile
    private var combinedEntries: List<SharedFileEntry> = emptyList()

    suspend fun loadInitial(fakeConfig: FakeShareConfig) = withContext(Dispatchers.IO) {
        val loaded = readIndexJson()
        rebuildInternal(loaded, fakeConfig)
    }

    suspend fun setRealFiles(files: List<SharedFileEntry>, fakeConfig: FakeShareConfig) =
        withContext(Dispatchers.IO) {
            writeIndexJson(files)
            rebuildInternal(files, fakeConfig)
        }

    suspend fun updateFakeConfig(fakeConfig: FakeShareConfig) = withContext(Dispatchers.IO) {
        rebuildInternal(_snapshot.value.realFiles, fakeConfig)
    }

    fun findByRemotePath(remotePath: String): SharedFileEntry? {
        val normalized = remotePath.replace('\\', '/').trimStart('/')
        return combinedEntries.firstOrNull {
            !it.isVirtual && (
                it.relativePath.replace('\\', '/').equals(normalized, ignoreCase = true) ||
                    it.name.equals(normalized.substringAfterLast('/'), ignoreCase = true)
                )
        }
    }

    fun findByTth(tth: String): SharedFileEntry? {
        val clean = tth.removePrefix("TTH:").trim()
        return combinedEntries.firstOrNull { !it.isVirtual && it.tth.equals(clean, ignoreCase = true) }
    }

    fun getFileListBytes(wantBz2: Boolean): ByteArray? {
        val target = if (wantBz2) fileListBz2File else fileListXmlFile
        return if (target.exists() && target.length() > 0L) target.readBytes() else null
    }

    fun searchEntries(
        terms: List<String>,
        minSizeBytes: Long,
        fileType: SearchFileType,
        maxResults: Int = 5
    ): List<SharedFileEntry> {
        if (combinedEntries.isEmpty() || terms.isEmpty()) return emptyList()
        val loweredTerms = terms.map { it.lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }
        if (loweredTerms.isEmpty()) return emptyList()

        return combinedEntries.asSequence()
            .filter { entry ->
                if (fileType == SearchFileType.TTH) {
                    val tthQuery = terms.first().removePrefix("TTH:")
                    entry.tth.equals(tthQuery, ignoreCase = true)
                } else {
                    entry.sizeBytes >= minSizeBytes &&
                        matchesType(entry.name, fileType) &&
                        loweredTerms.all { term ->
                            entry.name.lowercase(Locale.ROOT).contains(term) ||
                                entry.relativePath.lowercase(Locale.ROOT).contains(term)
                        }
                }
            }
            .take(maxResults)
            .toList()
    }

    private fun rebuildInternal(realFiles: List<SharedFileEntry>, fakeConfig: FakeShareConfig) {
        val virtualFiles = if (fakeConfig.enabled) generateVirtualEntries(fakeConfig) else emptyList()
        val all = realFiles + virtualFiles
        combinedEntries = all

        val xmlText = buildFilesXml(all)
        val xmlBytes = xmlText.toByteArray(Charsets.UTF_8)
        fileListXmlFile.writeBytes(xmlBytes)

        val bz2Bytes = compressBzip2(xmlBytes)
        FileOutputStream(fileListBz2File).use { it.write(bz2Bytes) }

        _snapshot.value = ShareCatalogSnapshot(
            realFiles = realFiles,
            fakeConfig = fakeConfig,
            fileListXmlBytes = xmlBytes.size,
            fileListBz2Bytes = bz2Bytes.size,
            updatedAtMillis = System.currentTimeMillis()
        )
    }

    private fun readIndexJson(): List<SharedFileEntry> {
        if (!indexJsonFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(indexJsonFile.readText())
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    add(
                        SharedFileEntry(
                            name = obj.optString("name"),
                            relativePath = obj.optString("path"),
                            sizeBytes = obj.optLong("size"),
                            contentUri = obj.optString("uri"),
                            tth = obj.optString("tth"),
                            isVirtual = false
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun writeIndexJson(files: List<SharedFileEntry>) {
        val arr = JSONArray()
        files.forEach { file ->
            arr.put(
                JSONObject().apply {
                    put("name", file.name)
                    put("path", file.relativePath)
                    put("size", file.sizeBytes)
                    put("uri", file.contentUri)
                    put("tth", file.tth)
                }
            )
        }
        indexJsonFile.writeText(arr.toString())
    }

    companion object {
        private val VIRTUAL_EXTENSIONS = listOf(".mkv", ".mp4", ".flac", ".iso", ".zip", ".pdf", ".7z")
        private val VIRTUAL_CATEGORIES = listOf("Video", "Music", "Soft", "Games", "Docs")

        fun generateVirtualEntries(config: FakeShareConfig): List<SharedFileEntry> {
            val count = config.fileCount.coerceIn(0, ShareCatalogSnapshot.MAX_VIRTUAL_FILES)
            val totalBytes = config.sizeGb.coerceAtLeast(0L) * ShareCatalogSnapshot.BYTES_PER_GB
            if (count == 0 || totalBytes <= 0L) return emptyList()

            val folder = config.folderName.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()
                .ifEmpty { "KZ_Archive" }
            val avgSize = (totalBytes / count).coerceAtLeast(1L)
            val remainder = totalBytes - (avgSize * count)

            return List(count) { idx ->
                val cat = VIRTUAL_CATEGORIES[idx % VIRTUAL_CATEGORIES.size]
                val ext = VIRTUAL_EXTENSIONS[idx % VIRTUAL_EXTENSIONS.size]
                val fileName = "${cat}_item_${(idx + 1).toString().padStart(4, '0')}$ext"
                val relPath = "$folder/$cat/$fileName"
                val size = if (idx == 0) avgSize + remainder else avgSize
                val (_, pseudoTth) = AdcProtocol.generatePidAndCid("fake:$relPath:$size")
                SharedFileEntry(
                    name = fileName,
                    relativePath = relPath,
                    sizeBytes = size,
                    contentUri = "",
                    tth = pseudoTth,
                    isVirtual = true
                )
            }
        }

        private class XmlDirNode(val name: String) {
            val dirs = linkedMapOf<String, XmlDirNode>()
            val files = mutableListOf<SharedFileEntry>()
        }

        fun buildFilesXml(entries: List<SharedFileEntry>): String {
            val root = XmlDirNode("")
            for (entry in entries) {
                val segments = entry.relativePath
                    .replace('\\', '/')
                    .split('/')
                    .filter { it.isNotBlank() }
                if (segments.size <= 1) {
                    root.files.add(entry)
                } else {
                    var current = root
                    for (i in 0 until segments.lastIndex) {
                        val dirName = segments[i]
                        current = current.dirs.getOrPut(dirName) { XmlDirNode(dirName) }
                    }
                    current.files.add(entry)
                }
            }

            val sb = StringBuilder(entries.size * 128 + 160)
            sb.append("<?xml version=\"1.0\" encoding=\"utf-8\" standalone=\"yes\"?>\n")
            sb.append("<FileListing Version=\"1\" CID=\"BEEDC\" Base=\"/\" Generator=\"BeeDC 1.0\">\n")
            appendDirNode(sb, root, depth = 1)
            sb.append("</FileListing>\n")
            return sb.toString()
        }

        private fun appendDirNode(sb: StringBuilder, node: XmlDirNode, depth: Int) {
            val indent = "\t".repeat(depth)
            for (child in node.dirs.values) {
                sb.append(indent).append("<Directory Name=\"").append(xmlEscape(child.name)).append("\">\n")
                appendDirNode(sb, child, depth + 1)
                sb.append(indent).append("</Directory>\n")
            }
            for (entry in node.files) {
                sb.append(indent).append("<File Name=\"").append(xmlEscape(entry.name))
                    .append("\" Size=\"").append(entry.sizeBytes).append("\"")
                if (entry.tth.isNotBlank()) {
                    sb.append(" TTH=\"").append(xmlEscape(entry.tth)).append("\"")
                }
                sb.append("/>\n")
            }
        }

        fun compressBzip2(input: ByteArray): ByteArray {
            val out = ByteArrayOutputStream()
            BZip2CompressorOutputStream(out).use { bz ->
                bz.write(input)
            }
            return out.toByteArray()
        }

        private fun matchesType(fileName: String, fileType: SearchFileType): Boolean {
            val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
            return when (fileType) {
                SearchFileType.ANY, SearchFileType.TTH -> true
                SearchFileType.AUDIO -> ext in setOf("mp3", "flac", "wav", "ogg", "m4a", "aac")
                SearchFileType.ARCHIVE -> ext in setOf("zip", "rar", "7z", "tar", "gz", "bz2", "iso")
                SearchFileType.DOCUMENT -> ext in setOf("pdf", "doc", "docx", "txt", "djvu", "epub", "fb2")
                SearchFileType.EXECUTABLE -> ext in setOf("apk", "exe", "msi", "deb", "sh")
                SearchFileType.IMAGE -> ext in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")
                SearchFileType.VIDEO -> ext in setOf("mp4", "mkv", "avi", "mov", "wmv", "webm", "ts")
                SearchFileType.FOLDER -> false
            }
        }

        private fun xmlEscape(raw: String): String = raw
            .replace("&", "&amp;")
            .replace("\"", "&quot;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
    }
}
