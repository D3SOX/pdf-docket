package me.d3sox.pdfwallet

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.d3sox.pdfwallet.barcode.BarcodeRenderer
import me.d3sox.pdfwallet.render.BarcodeScanStore
import me.d3sox.pdfwallet.render.DocumentRenderer
import me.d3sox.pdfwallet.settings.BarcodeSearchMode
import dagger.hilt.android.testing.HiltAndroidRule
import de.markusfisch.android.zxingcpp.ZxingCpp
import dagger.hilt.android.testing.HiltAndroidTest
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import javax.inject.Inject

/**
 * Renders the sample PDFs of testdata_1d and testdata_2d and checks that their barcode is found.
 */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class BarcodeDetectionTest {

    @get:Rule
    val hiltRule = HiltAndroidRule(this)

    @Inject lateinit var renderer: DocumentRenderer
    @Inject lateinit var barcodeRenderer: BarcodeRenderer
    @Inject lateinit var scanStore: BarcodeScanStore

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val copiedFiles = mutableListOf<File>()

    @Before
    fun setUp() {
        hiltRule.inject()
    }

    @After
    fun tearDown() {
        copiedFiles.forEach(File::delete)
        // the next run would otherwise load the saved scans instead of searching the pages
        runBlocking { scanStore.delete(copiedFiles.map { it.name }) }
    }

    /** Copies a test asset into the app's files, where the renderer expects documents. */
    private fun document(asset: String): String {
        val id = "test-$asset"
        val file = File(context.filesDir, id)
        instrumentation.context.assets.open(asset).use { input -> file.outputStream().use { input.copyTo(it) } }
        copiedFiles += file
        return id
    }

    private suspend fun barcodeCount(asset: String, mode: BarcodeSearchMode = BarcodeSearchMode.EXTENDED) =
        renderer.scanBarcodes(document(asset), mode, generateNewBarcode = false).last().barcodes.size

    @Test
    fun everySupportedFormat_isFound() = runTest {
        val samples = listOf(
            "aztec.pdf", "datamatrix.pdf", "datamatrix_erezept.pdf", "datamatrix_small.pdf", "pdf417.pdf",
            "qr.pdf", "qr_logo.pdf", "codabar.pdf", "code128.pdf", "code39.pdf", "code93.pdf", "ean13.pdf",
            "ean8.pdf", "itf.pdf", "usbca.pdf", "usbce.pdf",
        )
        val missed = samples.filter { barcodeCount(it) == 0 }
        missed.shouldBeEmpty()
    }

    @Test
    fun linearCodes_areCroppedWithoutTheirText() = runTest {
        // a blank first and last row means the bars end within the crop and no text below them is cut through,
        // except for EAN and UPC codes, whose guard bars reach down between the digits
        val samples = listOf("codabar.pdf", "code128.pdf", "code39.pdf", "code93.pdf", "itf.pdf")
        val cut = samples.filter { asset ->
            val crop = renderer.scanBarcodes(document(asset), BarcodeSearchMode.EXTENDED, generateNewBarcode = false)
                .last().barcodes.single().bitmap
            listOf(0, crop.height - 1).any { y -> (0 until crop.width).any { x -> crop.isDark(x, y) } }
        }
        cut.shouldBeEmpty()
    }

    private fun Bitmap.isDark(x: Int, y: Int): Boolean {
        val color = getPixel(x, y)
        return Color.red(color) + Color.green(color) + Color.blue(color) < 3 * 128
    }

    @Test
    fun preferredFormat_winsOverOthersOnThePage() = runTest {
        renderer.scanBarcodes(document("prefer_aztec.pdf"), BarcodeSearchMode.EXTENDED, generateNewBarcode = false)
            .last().barcodes.single().key shouldContain "-Aztec"
    }

    @Test
    fun differentBarcodesWithTheSameHash_areBothFound() = runTest {
        // "Aa" and "BB" have the same hash code
        fun qr(text: String) = ZxingCpp.encodeAsBitmap(
            content = text,
            format = ZxingCpp.BarcodeFormat.QRCode,
            width = 400,
            height = 400,
        )
        val page = createBitmap(1200, 600).apply { eraseColor(Color.WHITE) }
        Canvas(page).apply {
            drawBitmap(qr("Aa"), 100f, 100f, null)
            drawBitmap(qr("BB"), 700f, 100f, null)
        }

        barcodeRenderer.getBarcodes(page, tryExtraHard = false, generateNewBarcode = false).barcodes.size shouldBe 2
    }

    @Test
    fun otherFormats_areFoundButNotPreferred() = runTest {
        // the bar code below the QR code
        val page = createBitmap(800, 900).apply { eraseColor(Color.WHITE) }
        Canvas(page).apply {
            drawBitmap(ZxingCpp.encodeAsBitmap("ticket", ZxingCpp.BarcodeFormat.QRCode, 400, 400), 200f, 50f, null)
            drawBitmap(ZxingCpp.encodeAsBitmap("12345", ZxingCpp.BarcodeFormat.Code128, 400, 150), 200f, 650f, null)
        }

        val barcodes = barcodeRenderer.getBarcodes(page, tryExtraHard = false, generateNewBarcode = false).barcodes
        barcodes.map { it.preferred } shouldBe listOf(true, false)
        barcodes.map { it.key.substringBefore('-') } shouldBe listOf("QRCode", "Code128")
    }

    @Test
    fun newBarcode_isGeneratedWhenEnabled() = runTest {
        val document = document("qr.pdf")
        val (generated, cropped) = listOf(true, false).map {
            renderer.scanBarcodes(document, BarcodeSearchMode.REGULAR, generateNewBarcode = it).last().barcodes.single()
        }
        generated.key shouldBe cropped.key
        generated.bitmap.sameAs(cropped.bitmap) shouldBe false
    }

    @Test
    fun newBarcode_fallsBackToTheOriginalIfItCantBeGenerated() = runTest {
        // read as a PZN, whose text can't be encoded again
        val page = createBitmap(800, 400).apply { eraseColor(Color.WHITE) }
        Canvas(page).drawBitmap(
            ZxingCpp.encodeAsBitmap("-12345626", ZxingCpp.BarcodeFormat.Code39, 600, 150), 100f, 100f, null,
        )

        barcodeRenderer.getBarcodes(page, tryExtraHard = false, generateNewBarcode = true).barcodes.size shouldBe 1
    }

    @Test
    fun disabledSearch_findsNothing() = runTest {
        barcodeCount("qr.pdf", BarcodeSearchMode.DISABLED) shouldBe 0
    }

    @Test
    fun documentWithoutBarcode_hasNone() = runTest {
        barcodeCount("demo.pdf") shouldBe 0
    }
}
