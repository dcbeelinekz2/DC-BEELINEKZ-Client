package com.example.data.local

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.example.protocol.AdcProtocol
import com.example.util.AppDebugLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ShareIndexResult(
    val folderUri: String,
    val folderLabel: String,
    val fileCount: Int,
    val totalBytes: Long,
    val files: List<SharedFileEntry> = emptyList(),
    val scannedAtMillis: Long = System.currentTimeMillis()
)

/**
 * Zero-permission Storage Access Framework directory scanner capturing real share entries
 * so BeeDC can build files.xml.bz2 and serve real files to requesting peers.
 */
object ShareIndexer {
    private const val MAX_VISITED_NODES = 10_000
    private const val MAX_DEPTH = 6

    suspend fun indexTree(context: Context, treeUri: Uri): ShareIndexResult = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val rootLabel = queryDisplayName(context, treeUri, rootDocId)
            ?: treeUri.lastPathSegment?.substringAfterLast(':')?.ifBlank { "Шара" }
            ?: "Шара"

        val entries = mutableListOf<SharedFileEntry>()
        var totalBytes = 0L
        var visited = 0

        fun walk(parentDocId: String, prefixPath: String, depth: Int) {
            if (depth > MAX_DEPTH || visited >= MAX_VISITED_NODES) return
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE
            )
            runCatching {
                resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    while (cursor.moveToNext() && visited < MAX_VISITED_NODES) {
                        visited++
                        val docId = if (idCol >= 0) cursor.getString(idCol) else continue
                        val name = if (nameCol >= 0 && !cursor.isNull(nameCol)) cursor.getString(nameCol) else docId
                        val mime = if (mimeCol >= 0) cursor.getString(mimeCol) else ""
                        val relPath = if (prefixPath.isEmpty()) "$rootLabel/$name" else "$prefixPath/$name"
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            walk(docId, relPath, depth + 1)
                        } else {
                            val size = if (sizeCol >= 0 && !cursor.isNull(sizeCol)) {
                                cursor.getLong(sizeCol).coerceAtLeast(0L)
                            } else 0L
                            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                            val (_, tth) = AdcProtocol.generatePidAndCid("real:$relPath:$size")
                            totalBytes += size
                            entries.add(
                                SharedFileEntry(
                                    name = name,
                                    relativePath = relPath,
                                    sizeBytes = size,
                                    contentUri = docUri.toString(),
                                    tth = tth,
                                    isVirtual = false
                                )
                            )
                        }
                    }
                }
            }.onFailure { err ->
                AppDebugLog.error(
                    tag = "ShareIndexer",
                    message = "Не удалось прочитать папку шары: ${err.message}",
                    throwable = err,
                    context = mapOf("path" to prefixPath.ifEmpty { rootLabel }, "depth" to depth.toString())
                )
            }
        }

        walk(rootDocId, "", 0)
        ShareIndexResult(
            folderUri = treeUri.toString(),
            folderLabel = rootLabel,
            fileCount = entries.size,
            totalBytes = totalBytes,
            files = entries
        )
    }

    private fun queryDisplayName(context: Context, treeUri: Uri, docId: String): String? {
        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
        val projection = arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        return runCatching {
            context.contentResolver.query(docUri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
    }
}
