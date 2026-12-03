package me.d3sox.pdfwallet.render

import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BarcodeScanTest {

    private val ticket = PageBarcode(0, createBitmap(10, 10), "0-QRCode-1")
    private val advertisement = PageBarcode(0, createBitmap(10, 10), "0-QRCode-2")
    private val boardingPass = PageBarcode(0, createBitmap(30, 10), "0-Code128-3", preferred = false)
    private val nextPage = PageBarcode(1, createBitmap(10, 10), "1-QRCode-4")

    private fun BarcodeScan.shownKeys() = barcodes.map { it.key }

    @Test
    fun withoutChoice_showsThePreferredBarcodes() {
        val scan = BarcodeScan(2, listOf(ticket, advertisement, boardingPass, nextPage))

        scan.shownKeys() shouldContainExactly listOf("0-QRCode-1", "0-QRCode-2", "1-QRCode-4")
        scan.hasChoice shouldBe true
    }

    @Test
    fun chosenBarcodes_areShownInReadingOrder() {
        val scan = BarcodeScan(
            2,
            listOf(ticket, advertisement, boardingPass, nextPage),
            chosen = setOf("1-QRCode-4", "0-Code128-3"),
        )

        scan.shownKeys() shouldContainExactly listOf("0-Code128-3", "1-QRCode-4")
        scan.hasSeveralBarcodesPerPage shouldBe false
    }

    @Test
    fun chosenBarcodesThatAreNotFound_showThePreferredOnes() {
        val scan = BarcodeScan(1, listOf(ticket, boardingPass), chosen = setOf("3-QRCode-9"))

        scan.shownKeys() shouldContainExactly listOf("0-QRCode-1")
    }

    @Test
    fun chosenBarcodes_areWaitedForWhileLaterPagesAreScanned() {
        val scan = BarcodeScan(2, listOf(ticket), complete = false, chosen = setOf("1-QRCode-4"))

        scan.barcodes.shouldBeEmpty()
    }

    @Test
    fun singleBarcode_hasNoChoice() {
        BarcodeScan(1, listOf(ticket)).hasChoice shouldBe false
    }
}
