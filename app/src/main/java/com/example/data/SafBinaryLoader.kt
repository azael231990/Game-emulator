package com.example.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.example.pe.SamplePeBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class MountedFileEntry(
    val name: String,
    val sizeBytes: Long,
    val isDirectory: Boolean
)

object SafBinaryLoader {

    fun persistUriPermission(context: Context, uri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
    }

    fun resolveDisplayName(context: Context, uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    val name = cursor.getString(idx)
                    if (!name.isNullOrBlank()) return name
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "application.exe"
    }

    suspend fun loadExecutableBytes(context: Context, uriString: String): Result<ByteArray> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (uriString == SamplePeBuilder.SAMPLE_ASSET_ID) {
                    return@runCatching SamplePeBuilder.buildSamplePe()
                }
                val uri = Uri.parse(uriString)
                context.contentResolver.openInputStream(uri)?.use { input ->
                    input.readBytes()
                } ?: error("Cannot open selected executable URI.")
            }
        }

    suspend fun listMountedFolderFiles(context: Context, folderUriString: String): List<MountedFileEntry> =
        withContext(Dispatchers.IO) {
            runCatching {
                val treeUri = Uri.parse(folderUriString)
                val docId = DocumentsContract.getTreeDocumentId(treeUri)
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
                val entries = mutableListOf<MountedFileEntry>()
                val projection = arrayOf(
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_SIZE
                )
                context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    while (cursor.moveToNext()) {
                        val name = if (nameCol >= 0) cursor.getString(nameCol) ?: "" else ""
                        val mime = if (mimeCol >= 0) cursor.getString(mimeCol) ?: "" else ""
                        val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                        entries.add(
                            MountedFileEntry(
                                name = name,
                                sizeBytes = size,
                                isDirectory = mime == DocumentsContract.Document.MIME_TYPE_DIR
                            )
                        )
                    }
                }
                entries.sortedWith(compareBy<MountedFileEntry> { !it.isDirectory }.thenBy { it.name.lowercase() })
            }.getOrDefault(emptyList())
        }
}
