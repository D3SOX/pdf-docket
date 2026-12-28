package me.d3sox.pdfwallet

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.d3sox.pdfwallet.pdfimporter.PdfImportResult
import me.d3sox.pdfwallet.pdfimporter.PdfImporter
import me.d3sox.pdfwallet.pdfimporter.PendingCertificate
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import javax.inject.Inject

@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class PdfImporterTest {

    @get:Rule
    val hiltRule = HiltAndroidRule(this)

    @Inject lateinit var importer: PdfImporter

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val createdFiles = mutableListOf<File>()

    @Before
    fun setUp() {
        hiltRule.inject()
    }

    @After
    fun tearDown() {
        createdFiles.forEach(File::delete)
    }

    private fun source(name: String, write: (File) -> Unit): Uri {
        val file = File(context.filesDir, name).also(write)
        createdFiles += file
        return FileProvider.getUriForFile(context, "${context.packageName}.pdffileprovider", file)
    }

    private fun asset(name: String): Uri = source(name) { file ->
        instrumentation.context.assets.open(name).use { input -> file.outputStream().use { input.copyTo(it) } }
    }

    private suspend fun prepare(uri: Uri): PendingCertificate =
        importer.preparePendingFile(uri).shouldNotBeNull().also { createdFiles += File(context.filesDir, it.fileName) }

    @Test
    fun regularPdf_isImportedWithItsFileName() = runTest {
        val pending = prepare(asset("demo.pdf"))

        importer.importPendingFile(pending, password = null) shouldBe PdfImportResult.Success

        pending.documentName shouldBe "demo"
    }

    @Test
    fun protectedPdf_isImportedAfterTheRightPassword() = runTest {
        val pending = prepare(asset("password.pdf"))

        importer.importPendingFile(pending, password = null) shouldBe PdfImportResult.PasswordRequired
        importer.importPendingFile(pending, password = "wrong") shouldBe PdfImportResult.PasswordRequired
        importer.importPendingFile(pending, password = "test") shouldBe PdfImportResult.Success
    }

    @Test
    fun otherFile_failsToImport() = runTest {
        val pending = prepare(source("broken.pdf") { it.writeText("not a PDF") })

        importer.importPendingFile(pending, password = null) shouldBe PdfImportResult.ParsingError
    }
}
