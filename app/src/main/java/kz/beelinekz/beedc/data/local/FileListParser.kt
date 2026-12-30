package kz.beelinekz.beedc.data.local

import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream

data class FileListFile(
    val name: String,
    val fullPath: String,
    val sizeBytes: Long,
    val tth: String
)

data class FileListDirectory(
    val name: String,
    val fullPath: String,
    val subdirectories: MutableList<FileListDirectory> = mutableListOf(),
    val files: MutableList<FileListFile> = mutableListOf()
) {
    val totalFilesCount: Int
        get() = files.size + subdirectories.sumOf { it.totalFilesCount }

    val totalBytes: Long
        get() = files.sumOf { it.sizeBytes } + subdirectories.sumOf { it.totalBytes }

    fun findDirectory(path: String): FileListDirectory? {
        if (path.isBlank()) return this
        var current: FileListDirectory = this
        for (segment in path.split('/').filter { it.isNotBlank() }) {
            current = current.subdirectories.firstOrNull { it.name == segment } ?: return null
        }
        return current
    }

    fun searchAll(query: String, limit: Int = 200): List<FileListFile> {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return emptyList()
        val results = mutableListOf<FileListFile>()
        collectMatches(this, needle, results, limit)
        return results
    }

    private fun collectMatches(
        dir: FileListDirectory,
        needle: String,
        out: MutableList<FileListFile>,
        limit: Int
    ) {
        if (out.size >= limit) return
        for (file in dir.files) {
            if (out.size >= limit) return
            if (file.name.lowercase().contains(needle) ||
                file.fullPath.lowercase().contains(needle) ||
                file.tth.lowercase().contains(needle)
            ) {
                out.add(file)
            }
        }
        for (sub in dir.subdirectories) {
            if (out.size >= limit) return
            collectMatches(sub, needle, out, limit)
        }
    }
}

data class ParsedFileList(
    val title: String,
    val peerNick: String,
    val hubKey: String?,
    val root: FileListDirectory,
    val isLocalOwnShare: Boolean = false
)

/**
 * XXE-safe parser for DC++ `files.xml` and BZip2-compressed `files.xml.bz2` listings.
 */
object FileListParser {

    fun parseFile(
        file: File,
        title: String,
        peerNick: String,
        hubKey: String?,
        isLocalOwnShare: Boolean = false
    ): ParsedFileList {
        val isBz2 = file.name.endsWith(".bz2", ignoreCase = true)
        FileInputStream(file).use { fis ->
            val stream: InputStream = if (isBz2) {
                BZip2CompressorInputStream(BufferedInputStream(fis))
            } else {
                BufferedInputStream(fis)
            }
            stream.use { input ->
                return parseStream(input, title, peerNick, hubKey, isLocalOwnShare)
            }
        }
    }

    fun parseBytes(
        bytes: ByteArray,
        isBz2: Boolean,
        title: String = "files.xml",
        peerNick: String = "",
        hubKey: String? = null,
        isLocalOwnShare: Boolean = false
    ): ParsedFileList {
        val raw = ByteArrayInputStream(bytes)
        val stream: InputStream = if (isBz2) BZip2CompressorInputStream(raw) else raw
        stream.use { input ->
            return parseStream(input, title, peerNick, hubKey, isLocalOwnShare)
        }
    }

    private fun parseStream(
        input: InputStream,
        title: String,
        peerNick: String,
        hubKey: String?,
        isLocalOwnShare: Boolean
    ): ParsedFileList {
        val factory = XmlPullParserFactory.newInstance().apply {
            isNamespaceAware = false
        }
        val parser = factory.newPullParser().apply {
            // Android KXmlParser does not support Xerces disallow-doctype-decl; disable docdecl & entity processing safely
            runCatching { setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false) }
            runCatching { setFeature(XmlPullParser.FEATURE_VALIDATION, false) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }
        parser.setInput(input, "UTF-8")

        val root = FileListDirectory(name = "", fullPath = "")
        val stack = ArrayDeque<FileListDirectory>()
        stack.addLast(root)

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "Directory" -> {
                            val dirName = parser.getAttributeValue(null, "Name")?.trim().orEmpty()
                            if (dirName.isNotEmpty() && !dirName.contains("..")) {
                                val parent = stack.last()
                                val path = if (parent.fullPath.isEmpty()) dirName else "${parent.fullPath}/$dirName"
                                val dir = FileListDirectory(name = dirName, fullPath = path)
                                parent.subdirectories.add(dir)
                                stack.addLast(dir)
                            }
                        }
                        "File" -> {
                            val fileName = parser.getAttributeValue(null, "Name")?.trim().orEmpty()
                            val size = parser.getAttributeValue(null, "Size")?.toLongOrNull() ?: 0L
                            val tth = parser.getAttributeValue(null, "TTH")?.trim().orEmpty()
                            if (fileName.isNotEmpty()) {
                                val parent = stack.last()
                                val path = if (parent.fullPath.isEmpty()) fileName else "${parent.fullPath}/$fileName"
                                parent.files.add(
                                    FileListFile(
                                        name = fileName,
                                        fullPath = path,
                                        sizeBytes = size.coerceAtLeast(0L),
                                        tth = tth
                                    )
                                )
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "Directory" && stack.size > 1) {
                        stack.removeLast()
                    }
                }
            }
            event = parser.next()
        }

        return ParsedFileList(
            title = title,
            peerNick = peerNick,
            hubKey = hubKey,
            root = root,
            isLocalOwnShare = isLocalOwnShare
        )
    }
}
