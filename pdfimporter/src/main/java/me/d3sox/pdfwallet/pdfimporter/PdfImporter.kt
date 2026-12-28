package me.d3sox.pdfwallet.pdfimporter

import android.app.Application
import android.net.Uri
import me.d3sox.pdfwallet.logger.Logger
import me.d3sox.pdfwallet.pdfdecryptor.PdfDecryptor
import me.d3sox.pdfwallet.pdfrenderer.PdfRendererBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import java.util.UUID
import javax.inject.Inject

public interface PdfImporter {
    /** Copies the file into the app, returns null if that fails. */
    public suspend fun preparePendingFile(uri: Uri): PendingCertificate?

    /** Deletes the copy of a file that isn't imported after all. */
    public fun deletePendingFile(pendingFile: PendingCertificate)

    public suspend fun importPendingFile(pendingFile: PendingCertificate, password: String?): PdfImportResult

    /** Deletes the file a document was imported from, returns whether it worked. */
    public suspend fun deleteSourceFile(uri: Uri): Boolean
}

internal class PdfImporterImpl @Inject constructor(
    private val app: Application,
    private val fileRepo: FileImportRepo,
    private val pdfDecryptor: PdfDecryptor,
    private val logger: Logger,
) : PdfImporter {

    @Suppress("TooGenericExceptionCaught")
    override suspend fun preparePendingFile(uri: Uri): PendingCertificate? {
        val fileName = "${UUID.randomUUID()}.pdf"
        return try {
            fileRepo.copyToApp(uri, fileName).also { logger.logDebug(it) }
        } catch (e: CancellationException) {
            // the app was left while copying
            fileRepo.deleteFile(fileName)
            throw e
        } catch (e: Exception) {
            // e.g. a cloud provider aborted the download or the disk is full
            fileRepo.deleteFile(fileName)
            logger.logError(e.toString())
            null
        }
    }

    override fun deletePendingFile(pendingFile: PendingCertificate): Unit = fileRepo.deleteFile(pendingFile.fileName)

    override suspend fun importPendingFile(pendingFile: PendingCertificate, password: String?): PdfImportResult =
        if (password == null) open(pendingFile) else importPasswordProtectedPdf(pendingFile, password)

    override suspend fun deleteSourceFile(uri: Uri): Boolean = fileRepo.deleteSource(uri)

    @Suppress("TooGenericExceptionCaught")
    private suspend fun importPasswordProtectedPdf(pendingFile: PendingCertificate, password: String): PdfImportResult {
        return try {
            val file = fileRepo.getFile(pendingFile.fileName)
            if (!pdfDecryptor.decrypt(password = password, file = file)) return PdfImportResult.PasswordRequired
            // the renderer can't open a document that is still protected
            open(pendingFile).takeIf { it != PdfImportResult.PasswordRequired } ?: PdfImportResult.ParsingError
        } catch (e: Exception) {
            // e.g. a full disk, which isn't the password's fault
            failed(e)
        } catch (e: OutOfMemoryError) {
            // PDFBox keeps the whole document in memory
            failed(e)
        }
    }

    /**
     * Opens the pending file with Android's renderer, which shows the documents later. Only protected PDFs need PDFBox,
     * which can't read some PDFs that the renderer shows fine.
     */
    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private suspend fun open(pendingFile: PendingCertificate): PdfImportResult {
        val renderer = PdfRendererBuilder.create(app, fileName = pendingFile.fileName, renderContext = Dispatchers.IO)
        return try {
            renderer.loadFile()
            PdfImportResult.Success
        } catch (e: SecurityException) {
            // the renderer's way of saying that the document needs a password
            PdfImportResult.PasswordRequired
        } catch (e: Exception) {
            failed(e)
        } catch (e: OutOfMemoryError) {
            failed(e)
        } finally {
            renderer.close()
        }
    }

    private fun failed(e: Throwable): PdfImportResult {
        if (e is CancellationException) throw e
        logger.logError(e.toString())
        return PdfImportResult.ParsingError
    }
}

public sealed class PdfImportResult {
    public data object Success : PdfImportResult()
    public data object PasswordRequired : PdfImportResult()
    public data object ParsingError : PdfImportResult()
}
