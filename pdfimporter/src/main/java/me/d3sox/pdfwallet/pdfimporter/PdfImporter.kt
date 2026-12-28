package me.d3sox.pdfwallet.pdfimporter

import android.content.Context
import android.net.Uri
import me.d3sox.pdfwallet.pdfdecryptor.PdfDecryptor
import me.d3sox.pdfwallet.pdfrenderer.PdfPageRenderer
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import java.util.UUID
import javax.inject.Inject

public class PdfImporter @Inject internal constructor(
    @ApplicationContext private val context: Context,
    private val fileRepo: FileImportRepo,
    private val pdfDecryptor: PdfDecryptor,
) {
    /** Copies the file into the app, returns null if that fails. */
    public suspend fun preparePendingFile(uri: Uri): PendingCertificate? {
        val fileName = "${UUID.randomUUID()}.pdf"
        return try {
            fileRepo.copyToApp(uri, fileName)
        } catch (e: CancellationException) {
            // the app was left while copying
            fileRepo.getFile(fileName).delete()
            throw e
        } catch (_: Exception) {
            // e.g. a cloud provider aborted the download or the disk is full
            fileRepo.getFile(fileName).delete()
            null
        }
    }

    /** Deletes the copy of a file that isn't imported after all. */
    public fun deletePendingFile(pendingFile: PendingCertificate) {
        fileRepo.getFile(pendingFile.fileName).delete()
    }

    public suspend fun importPendingFile(pendingFile: PendingCertificate, password: String?): PdfImportResult =
        if (password == null) open(pendingFile) else importPasswordProtectedPdf(pendingFile, password)

    /** Deletes the file a document was imported from, returns whether it worked. */
    public suspend fun deleteSourceFile(uri: Uri): Boolean = fileRepo.deleteSource(uri)

    private suspend fun importPasswordProtectedPdf(pendingFile: PendingCertificate, password: String): PdfImportResult =
        try {
            if (!pdfDecryptor.decrypt(password, fileRepo.getFile(pendingFile.fileName))) {
                PdfImportResult.PasswordRequired
            } else {
                // the renderer can't open a document that is still protected
                open(pendingFile).takeIf { it != PdfImportResult.PasswordRequired } ?: PdfImportResult.ParsingError
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // e.g. a full disk, which isn't the password's fault
            PdfImportResult.ParsingError
        } catch (_: OutOfMemoryError) {
            // PDFBox keeps the whole document in memory
            PdfImportResult.ParsingError
        }

    /**
     * Opens the pending file with Android's renderer, which shows the documents later. Only protected PDFs need PDFBox,
     * which can't read some PDFs that the renderer shows fine.
     */
    private suspend fun open(pendingFile: PendingCertificate): PdfImportResult {
        val renderer = PdfPageRenderer(context, fileName = pendingFile.fileName, dispatcher = Dispatchers.IO)
        return try {
            renderer.loadFile()
            PdfImportResult.Success
        } catch (e: CancellationException) {
            throw e
        } catch (_: SecurityException) {
            // the renderer's way of saying that the document needs a password
            PdfImportResult.PasswordRequired
        } catch (_: Exception) {
            PdfImportResult.ParsingError
        } catch (_: OutOfMemoryError) {
            PdfImportResult.ParsingError
        } finally {
            renderer.close()
        }
    }
}

public sealed class PdfImportResult {
    public data object Success : PdfImportResult()
    public data object PasswordRequired : PdfImportResult()
    public data object ParsingError : PdfImportResult()
}
