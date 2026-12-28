package me.d3sox.pdfwallet.pdfrenderer

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.sqrt

private const val REGULAR_PDF_RESOLUTION_MULTIPLIER = 2
private const val IMPROVED_PDF_RESOLUTION_MULTIPLIER = 4
private const val MAX_BITMAP_SIZE = 100 * 1024 * 1024
private const val HEAP_SHARE_PER_BITMAP = 4
private const val BYTES_PER_PIXEL = 4

/** Renders the pages of the app's file with the [fileName], which stays open from the first page until [close]. */
public class PdfPageRenderer(
    context: Context,
    fileName: String,
    private val dispatcher: CoroutineDispatcher,
) {
    private val file = File(context.filesDir, fileName)
    private val isLowRamDevice = context.getSystemService(ActivityManager::class.java).isLowRamDevice

    private var renderer: PdfRenderer? = null
    private var fileDescriptor: ParcelFileDescriptor? = null

    public suspend fun loadFile(): Unit = withContext(dispatcher) {
        // Loading again would otherwise leak the previous file descriptor
        close()
        val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        fileDescriptor = descriptor
        renderer = PdfRenderer(descriptor).also { it.openPage(0).use { } }
    }

    /** Returns 0 if the file can't be opened. */
    public suspend fun getPageCount(): Int = withContext(dispatcher) {
        try {
            if (renderer == null) loadFile()
            renderer?.pageCount ?: 0
        } catch (_: Exception) {
            0
        }
    }

    public fun close() {
        try {
            renderer?.use {}
            fileDescriptor?.use {}
        } catch (_: Exception) {}
        renderer = null
        fileDescriptor = null
    }

    /** Renders the page at most [maxWidth] pixels wide, if given, which is cheaper than scaling it down later */
    public suspend fun renderPage(
        pageIndex: Int,
        highResolution: Boolean,
        maxWidth: Int? = null,
    ): Bitmap? = withContext(dispatcher) {
        // e.g. a file or page that can't be opened, or too little memory even for the smaller bitmap
        try {
            if (renderer == null) loadFile()
            renderer?.openPage(pageIndex)?.use { page ->
                // rendering can't be interrupted
                if (isActive) page.render(highResolution, maxWidth) else null
            }
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    private fun PdfRenderer.Page.render(highResolution: Boolean, maxWidth: Int?): Bitmap =
        createBitmap(highResolution, maxWidth).also {
            render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        }

    // Before Android 8, bitmaps count against the app's Java heap, so large pages could run out of memory
    private val maxBitmapSize: Int =
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            min(MAX_BITMAP_SIZE.toLong(), Runtime.getRuntime().maxMemory() / HEAP_SHARE_PER_BITMAP).toInt()
        } else {
            MAX_BITMAP_SIZE
        }

    private fun PdfRenderer.Page.createBitmap(highResolution: Boolean, maxWidth: Int?): Bitmap {
        val multiplier = when {
            isLowRamDevice -> 1
            highResolution -> IMPROVED_PDF_RESOLUTION_MULTIPLIER
            else -> REGULAR_PDF_RESOLUTION_MULTIPLIER
        }
        // Scale before allocating, so the bitmap never exceeds the size limit, even for huge pages
        val maxScale = min(
            sqrt(maxBitmapSize / (width.toDouble() * height * BYTES_PER_PIXEL)),
            maxWidth?.let { it.toDouble() / width } ?: Double.MAX_VALUE,
        )
        val bitmap = try {
            createScaledBitmap(min(multiplier.toDouble(), maxScale))
        } catch (_: OutOfMemoryError) {
            createScaledBitmap(min(1.0, maxScale))
        }

        // Pages can be transparent, so render them onto white
        Canvas(bitmap).drawColor(Color.WHITE)

        return bitmap
    }

    // The page is rendered without a transform, so its content is scaled to fit the bitmap
    private fun PdfRenderer.Page.createScaledBitmap(scale: Double): Bitmap {
        val maxPixels = maxBitmapSize / BYTES_PER_PIXEL
        // Rounding a very narrow page up to 1 pixel could otherwise push the bitmap over the limit
        val bitmapWidth = (width * scale).toInt().coerceIn(1, maxPixels)
        val bitmapHeight = (height * scale).toInt().coerceIn(1, maxPixels / bitmapWidth)
        return Bitmap.createBitmap(bitmapWidth, bitmapHeight, Bitmap.Config.ARGB_8888)
    }
}
