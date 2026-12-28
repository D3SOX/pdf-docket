package me.d3sox.pdfwallet.barcode

import android.graphics.Bitmap
import android.graphics.Rect
import androidx.core.graphics.scale
import me.d3sox.pdfwallet.coroutines.dispatcher.di.DefaultDispatcher
import de.markusfisch.android.zxingcpp.ZxingCpp
import de.markusfisch.android.zxingcpp.ZxingCpp.toBitmap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.ceil

private const val BARCODE_SIZE = 400
private const val RENDER_MULTIPLIER = 10
private const val BARCODE_FOREGROUND_COLOR = 0xff000000.toInt()
private const val BARCODE_BACKGROUND_COLOR = 0xffffffff.toInt()
private const val KEY_HASH_BYTES = 8
private const val CROP_PADDING = 0.1f
// zxing-cpp's position of a linear code missed up to 2% of the bar height in the sample codes
private const val LINEAR_BAR_MARGIN = 0.03f

private val matrixFormats = listOf(
    ZxingCpp.BarcodeFormat.Aztec,
    ZxingCpp.BarcodeFormat.DataMatrix,
    ZxingCpp.BarcodeFormat.PDF417,
    ZxingCpp.BarcodeFormat.QRCode,
)

private val linearFormats = listOf(
    ZxingCpp.BarcodeFormat.UPCA,
    ZxingCpp.BarcodeFormat.UPCE,
    ZxingCpp.BarcodeFormat.EAN8,
    ZxingCpp.BarcodeFormat.EAN13,
    ZxingCpp.BarcodeFormat.Code39,
    ZxingCpp.BarcodeFormat.Code93,
    ZxingCpp.BarcodeFormat.Code128,
    ZxingCpp.BarcodeFormat.Codabar,
    ZxingCpp.BarcodeFormat.ITF,
)

private val preferredPriority = matrixFormats + linearFormats

/**
 * Results may report a specific variant (e.g. a QR code model) of a requested format family.
 */
private fun ZxingCpp.BarcodeFormat.priority(): Int =
    preferredPriority.indexOfFirst { name.startsWith(it.name) }.takeIf { it >= 0 } ?: Int.MAX_VALUE

/** The low byte of a format's value is its symbology, e.g. Code 39 for PZN codes */
private val ZxingCpp.BarcodeFormat.symbology: Int
    get() = value and 0xff

private fun ZxingCpp.BarcodeFormat.isLinear(): Boolean = linearFormats.any { it.symbology == symbology }

private val readerOptions = ZxingCpp.ReaderOptions(
    formats = preferredPriority.toSet(),
    tryHarder = true,
    tryRotate = true,
    tryInvert = true,
    tryDownscale = true,
    // e.g. one page with several tickets
    maxNumberOfSymbols = 0xff,
)

private data class BarcodeHit(
    val result: ZxingCpp.Result,
    val cropRect: Rect
) {
    val key: String by lazy {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(result.rawBytes)
        digest.update(result.text.toByteArray())
        // shortened, a page has only a few barcodes
        "${result.format.name}-${digest.digest().take(KEY_HASH_BYTES).joinToString("") { "%02x".format(it) }}"
    }
}

/**
 * [key] identifies the barcode by its format and content, so it's the same whether it's cropped out or created anew.
 * [preferred] is true for the barcodes of the preferred format of their page, e.g. a ticket code
 * instead of an advertisement.
 */
public data class FoundBarcode(val bitmap: Bitmap, val key: String, val preferred: Boolean)

/**
 * [complete] is false if a part of the page couldn't be searched, e.g. for lack of memory.
 */
public data class PageBarcodes(val barcodes: List<FoundBarcode>, val complete: Boolean)

public interface BarcodeRenderer {
    /** Returns the barcodes of the page in reading order. */
    public suspend fun getBarcodes(
        document: Bitmap,
        tryExtraHard: Boolean,
        generateNewBarcode: Boolean
    ): PageBarcodes
}

internal class BarcodeRendererImpl @Inject constructor(
    @DefaultDispatcher private val dispatcher: CoroutineDispatcher,
) : BarcodeRenderer {

    override suspend fun getBarcodes(
        document: Bitmap,
        tryExtraHard: Boolean,
        generateNewBarcode: Boolean,
    ): PageBarcodes = withContext(dispatcher) {
        // The crop rectangles are independent, so they are searched in parallel
        val results = document.getCropRectangles(tryExtraHard).map { cropRect ->
            async { document.readBarcodes(cropRect) }
        }.awaitAll()
        val hits = results.filterNotNull().flatten()
            // the overlapping crop rectangles find the same barcode several times
            .distinctBy { it.key }
            .sortedWith(compareBy({ it.top }, { it.left }))
        val preferredPriority = hits.minOfOrNull { it.result.format.priority() }
        val barcodes = hits.mapNotNull { hit ->
            if (!isActive) return@withContext PageBarcodes(emptyList(), complete = false)
            encodeBarcodeAsBitmap(
                hit = hit,
                source = document,
                generateNewBarcode = generateNewBarcode
            )?.let { FoundBarcode(it, hit.key, preferred = hit.result.format.priority() == preferredPriority) }
        }
        PageBarcodes(barcodes, complete = results.none { it == null })
    }

    /** Returns null if the search failed. */
    private fun Bitmap.readBarcodes(cropRect: Rect): List<BarcodeHit>? = try {
        ZxingCpp.readBitmap(
            bitmap = this,
            cropRect = cropRect,
            rotation = 0,
            options = readerOptions,
        )?.map { BarcodeHit(it, cropRect) } ?: emptyList()
    } catch (_: Exception) {
        null
    } catch (_: OutOfMemoryError) {
        null
    }

    private val BarcodeHit.top: Int
        get() = cropRect.top + minOf(result.position.topLeft.y, result.position.topRight.y)

    private val BarcodeHit.left: Int
        get() = cropRect.left + minOf(result.position.topLeft.x, result.position.bottomLeft.x)

    @Suppress("MagicNumber")
    private fun Bitmap.getCropRectangles(tryExtraHard: Boolean): List<Rect> {
        val list = mutableListOf(Rect(0, 0, width, height))
        if (tryExtraHard) {
            list += getCropRectangles(3, 1)
            list += getCropRectangles(4, 1)
            list += getCropRectangles(5, 1)
        }
        return list
    }

    private fun Bitmap.getCropRectangles(
        divisorLongerSize: Int,
        divisorShorterSize: Int
    ): List<Rect> {
        val divisorX: Int
        val divisorY: Int

        if (width > height) {
            divisorX = divisorLongerSize
            divisorY = divisorShorterSize
        } else {
            divisorX = divisorShorterSize
            divisorY = divisorLongerSize
        }

        val tempX = width / divisorX
        val tempY = height / divisorY

        val rects = mutableListOf<Rect>()
        for (x in 0 until divisorX) {
            for (y in 0 until divisorY) {
                rects += Rect(
                    tempX * x,
                    tempY * y,
                    tempX * (x + 1),
                    tempY * (y + 1)
                )
            }
        }
        return rects
    }

    private fun encodeBarcodeAsBitmap(
        source: Bitmap,
        hit: BarcodeHit,
        generateNewBarcode: Boolean,
    ): Bitmap? {
        val newBarcode = if (generateNewBarcode) generateBarcode(hit.result) else null
        return newBarcode ?: cropBarcodeBoundingBox(source, hit)
    }

    /** Returns null if it can't be generated, e.g. a PZN, whose text is longer than the one it's encoded from. */
    @Suppress("ComplexCondition")
    private fun generateBarcode(result: ZxingCpp.Result): Bitmap? = try {
        val bitMatrix = result.symbol
        if (bitMatrix == null || bitMatrix.data.isEmpty() || bitMatrix.width == 0 || bitMatrix.height == 0) {
            createBarcodeFromBytesOrText(result)
        } else {
            createBarcodeFromBitMatrix(bitMatrix)
        }
    } catch (_: Exception) {
        null
    } catch (_: OutOfMemoryError) {
        null
    }

    private fun createBarcodeFromBitMatrix(bitMatrix: ZxingCpp.BitMatrix): Bitmap {
        val src = bitMatrix.toBitmap(
            setColor = BARCODE_FOREGROUND_COLOR,
            unsetColor = BARCODE_BACKGROUND_COLOR,
        )

        val dstWidth = src.width * RENDER_MULTIPLIER
        val dstHeight = src.height * RENDER_MULTIPLIER

        return src.scale(dstWidth, dstHeight, false)
    }

    private fun createBarcodeFromBytesOrText(originalCode: ZxingCpp.Result): Bitmap {
        val content = if (originalCode.contentType == ZxingCpp.ContentType.TEXT) {
            originalCode.text
        } else {
            originalCode.rawBytes
        }

        return ZxingCpp.encodeAsBitmap(
            content = content,
            format = originalCode.format,
            width = BARCODE_SIZE,
            height = BARCODE_SIZE,
            setColor = BARCODE_FOREGROUND_COLOR,
            unsetColor = BARCODE_BACKGROUND_COLOR,
            addQuietZones = false,
        )
    }

    @Suppress("ReturnCount")
    private fun cropBarcodeBoundingBox(
        source: Bitmap,
        hit: BarcodeHit
    ): Bitmap? {
        val pos = hit.result.position
        val cropRect = hit.cropRect

        val xs = intArrayOf(
            pos.topLeft.x + cropRect.left,
            pos.topRight.x + cropRect.left,
            pos.bottomLeft.x + cropRect.left,
            pos.bottomRight.x + cropRect.left
        )

        val ys = intArrayOf(
            pos.topLeft.y + cropRect.top,
            pos.topRight.y + cropRect.top,
            pos.bottomLeft.y + cropRect.top,
            pos.bottomRight.y + cropRect.top
        )

        val minX = xs.min()
        val maxX = xs.max()
        val minY = ys.min()
        val maxY = ys.max()

        if (minX >= maxX || minY >= maxY) return null

        var padX = ((maxX - minX) * CROP_PADDING).toInt()
        var padY = ((maxY - minY) * CROP_PADDING).toInt()
        if (hit.result.format.isLinear()) {
            // The position spans the bars only, so padding across them would cut through the digits printed
            // next to them. Only a small margin is kept, as the bars reach a bit beyond the scanned rows.
            val horizontal = abs(pos.topRight.x - pos.topLeft.x) >= abs(pos.topRight.y - pos.topLeft.y)
            if (horizontal) {
                padY = ceil((maxY - minY) * LINEAR_BAR_MARGIN).toInt()
            } else {
                padX = ceil((maxX - minX) * LINEAR_BAR_MARGIN).toInt()
            }
        }

        val left = (minX - padX).coerceAtLeast(0)
        val top = (minY - padY).coerceAtLeast(0)
        val right = (maxX + padX).coerceAtMost(source.width)
        val bottom = (maxY + padY).coerceAtMost(source.height)

        val width = right - left
        val height = bottom - top
        if (width <= 0 || height <= 0) return null

        return Bitmap.createBitmap(source, left, top, width, height)
    }
}
