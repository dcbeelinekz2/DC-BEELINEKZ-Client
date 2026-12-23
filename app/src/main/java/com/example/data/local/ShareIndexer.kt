package com.example.data.local

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ShareIndexResult(
    val folderUri: String,
    val folderLabel: String,
    val fileCount: Int,
    val totalBytes: Long,
    val scannedAtMillis: Long = System.currentTimeMillis()
)

/**
 * Zero-permission Storage Access Framework directory scanner for computing real shared bytes.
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

        var fileCount = 0
        var totalBytes = 0L
        var visited = 0

        fun walk(parentDocId: String, depth: Int) {
            if (depth > MAX_DEPTH || visited >= MAX_VISITED_NODES) return
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE
            )
            runCatching {
                resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    while (cursor.moveToNext() && visited < MAX_VISITED_NODES) {
                        visited++
                        val docId = if (idCol >= 0) cursor.getString(idCol) else continue
                        val mime = if (mimeCol >= 0) cursor.getString(mimeCol) else ""
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            walk(docId, depth + 1)
                        } else {
                            fileCount++
                            if (sizeCol >= 0 && !cursor.isNull(sizeCol)) {
                                totalBytes += cursor.getLong(sizeCol).coerceAtLeast(0L)
                            }
                        }
                    }
                }
            }
        }

        walk(rootDocId, 0)
        ShareIndexResult(
            folderUri = treeUri.toString(),
            folderLabel = rootLabel,
            fileCount = fileCount,
            totalBytes = totalBytes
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
