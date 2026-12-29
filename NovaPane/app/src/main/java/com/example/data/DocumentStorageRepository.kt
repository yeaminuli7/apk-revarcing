package com.example.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A document exposed by an installed DocumentsProvider. */
data class DocumentFile(
    val uri: Uri,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModifiedMs: Long
)

/**
 * Small SAF adapter used for user-granted provider roots. It deliberately does
 * not modify another app's APK or attempt to bypass Android storage rules.
 */
class DocumentStorageRepository(context: Context) {
    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver

    suspend fun listChildren(rootUri: Uri, currentUri: Uri): Result<List<DocumentFile>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val documentId = if (DocumentsContract.isTreeUri(currentUri)) {
                    DocumentsContract.getTreeDocumentId(currentUri)
                } else {
                    DocumentsContract.getDocumentId(currentUri)
                }
                val queryUri = DocumentsContract.buildDocumentUriUsingTree(rootUri, documentId)
                val projection = arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_SIZE,
                    DocumentsContract.Document.COLUMN_LAST_MODIFIED
                )
                val cursor = resolver.query(queryUri, projection, null, null, null)
                    ?: throw IllegalStateException("This provider returned no document list")
                cursor.use { result ->
                    val files = mutableListOf<DocumentFile>()
                    val idColumn = result.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameColumn = result.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeColumn = result.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeColumn = result.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    val modifiedColumn = result.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                    if (idColumn < 0) throw IllegalStateException("Provider did not return document IDs")
                    while (result.moveToNext()) {
                        val id = result.getString(idColumn) ?: continue
                        val name = if (nameColumn >= 0) result.getString(nameColumn) else null
                        val mime = if (mimeColumn >= 0) result.getString(mimeColumn) else null
                        val size = if (sizeColumn >= 0 && !result.isNull(sizeColumn)) result.getLong(sizeColumn) else 0L
                        val modified = if (modifiedColumn >= 0 && !result.isNull(modifiedColumn)) {
                            result.getLong(modifiedColumn)
                        } else 0L
                        files += DocumentFile(
                            uri = DocumentsContract.buildDocumentUriUsingTree(rootUri, id),
                            name = name?.takeIf { it.isNotBlank() } ?: id,
                            isDirectory = mime == DocumentsContract.Document.MIME_TYPE_DIR,
                            sizeBytes = size.coerceAtLeast(0L),
                            lastModifiedMs = modified
                        )
                    }
                    files.sortedWith(compareBy<DocumentFile> { !it.isDirectory }.thenBy { it.name.lowercase() })
                }
            }
        }

    suspend fun createDocument(parentUri: Uri, rootUri: Uri, name: String, directory: Boolean): Result<Uri> =
        withContext(Dispatchers.IO) {
            runCatching {
                val safeName = WorkspaceRepository.requireSafeFileName(name)
                val parent = asDocumentUri(rootUri, parentUri)
                val mime = if (directory) DocumentsContract.Document.MIME_TYPE_DIR else "text/plain"
                DocumentsContract.createDocument(resolver, parent, mime, safeName)
                    ?: throw IllegalStateException("Provider could not create the document")
            }
        }

    suspend fun renameDocument(documentUri: Uri, newName: String): Result<Uri> =
        withContext(Dispatchers.IO) {
            runCatching {
                val safeName = WorkspaceRepository.requireSafeFileName(newName)
                DocumentsContract.renameDocument(resolver, documentUri, safeName)
                    ?: throw IllegalStateException("Provider could not rename the document")
            }
        }

    suspend fun deleteDocument(documentUri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (!DocumentsContract.deleteDocument(resolver, documentUri)) {
                throw IllegalStateException("Provider could not delete the document")
            }
        }
    }

    fun openDocument(documentUri: Uri) {
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(documentUri, resolver.getType(documentUri) ?: "*/*")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (appContext !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        appContext.startActivity(intent)
    }

    fun asDocumentUri(rootUri: Uri, currentUri: Uri): Uri {
        val documentId = if (DocumentsContract.isTreeUri(currentUri)) {
            DocumentsContract.getTreeDocumentId(currentUri)
        } else {
            DocumentsContract.getDocumentId(currentUri)
        }
        return DocumentsContract.buildDocumentUriUsingTree(rootUri, documentId)
    }
}
