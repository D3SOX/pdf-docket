package me.d3sox.pdfwallet.pdfdecryptor

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

public class PdfDecryptor @Inject constructor() {

    /** Replaces the file with a copy without the password, returns false if the password is wrong. */
    public suspend fun decrypt(password: String, file: File): Boolean = withContext(Dispatchers.IO) {
        // PDFBox reads lazily from the file, so saving into it directly could corrupt the document
        val decrypted = File.createTempFile("decrypted", ".pdf", file.absoluteFile.parentFile)
        try {
            val document = try {
                PDDocument.load(file, password)
            } catch (_: InvalidPasswordException) {
                return@withContext false
            }
            document.use {
                it.isAllSecurityToBeRemoved = true
                decrypted.outputStream().use(it::save)
            }
            check(decrypted.renameTo(file)) { "Couldn't replace ${file.name} with its decrypted copy" }
            true
        } finally {
            decrypted.delete()
        }
    }
}
