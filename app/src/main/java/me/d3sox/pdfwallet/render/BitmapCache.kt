package me.d3sox.pdfwallet.render

import android.graphics.Bitmap
import android.util.LruCache

object BitmapCache {
    private val maxMemoryKb = (Runtime.getRuntime().maxMemory() / 1024).toInt()

    val pages: LruCache<String, Bitmap> = lruCache()

    /** Apart from the pages, a single one of which can be as large as all thumbnails. */
    val thumbnails: LruCache<String, Bitmap> = lruCache()

    /** Barcode scans, limited by the size of their barcodes, since a document can have many large ones. */
    val scans = object : LruCache<String, BarcodeScan>(maxMemoryKb / 16) {
        // at least 1, so scans without barcodes are limited as well
        override fun sizeOf(key: String, scan: BarcodeScan): Int =
            (scan.found.sumOf { it.bitmap.byteCount.toLong() } / 1024).toInt().coerceAtLeast(1)
    }

    @Suppress("MagicNumber")
    private fun lruCache() = object : LruCache<String, Bitmap>(maxMemoryKb / 8) {
        override fun sizeOf(key: String, bitmap: Bitmap): Int = bitmap.byteCount / 1024
    }

    fun evictAll() {
        pages.evictAll()
        thumbnails.evictAll()
        scans.evictAll()
    }
}
