package me.d3sox.pdfwallet.pdfdecryptor

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PdfDecryptorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val decryptor = PdfDecryptor()

    private fun copyOf(name: String): File =
        File("../testdata_generic/$name").copyTo(tempFolder.root.resolve(name))

    @Test
    fun decrypt_replacesFileWithUnprotectedCopy() = runTest {
        val file = copyOf("password.pdf")

        decryptor.decrypt("test", file) shouldBe true

        PDDocument.load(file).close()
        tempFolder.root.list()!!.toList() shouldBe listOf("password.pdf")
    }

    @Test
    fun decrypt_keepsFileOnWrongPassword() = runTest {
        val file = copyOf("password.pdf")

        decryptor.decrypt("wrong", file) shouldBe false

        shouldThrow<InvalidPasswordException> { PDDocument.load(file) }
        tempFolder.root.list()!!.toList() shouldBe listOf("password.pdf")
    }
}
