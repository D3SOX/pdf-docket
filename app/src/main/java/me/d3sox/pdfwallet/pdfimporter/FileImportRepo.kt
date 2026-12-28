package me.d3sox.pdfwallet.pdfimporter

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

internal class FileImportRepo @Inject constructor(@ApplicationContext private val context: Context) {

    suspend fun copyToApp(uri: Uri, fileName: String): PendingCertificate = withContext(Dispatchers.IO) {
        context.contentResolver.openInputStream(uri)?.use { input ->
            getFile(fileName).outputStream().use(input::copyTo)
        }
        PendingCertificate(fileName = fileName, documentName = documentName(uri))
    }

    /** The file name without the extension, empty if it's unknown */
    private fun documentName(uri: Uri): String {
        val name = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                cursor.takeIf { it.moveToFirst() }?.getString(0)
            }
        }.getOrNull().orEmpty()
        return if (name.endsWith(".pdf", ignoreCase = true)) name.dropLast(".pdf".length) else name
    }

    suspend fun deleteSource(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        // a document shared back to this app is the app's own copy
        if (uri.authority == "${context.packageName}.pdffileprovider") return@withContext false
        // e.g. the app that shared the file only granted read access
        runCatching {
            if (DocumentsContract.isDocumentUri(context, uri)) {
                DocumentsContract.deleteDocument(context.contentResolver, uri)
            } else {
                context.contentResolver.delete(uri, null, null) > 0
            }
        }.getOrDefault(false)
    }

    fun getFile(fileName: String): File = File(context.filesDir, fileName)
}
