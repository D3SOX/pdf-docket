package me.d3sox.pdfwallet.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import me.d3sox.pdfwallet.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

private const val INDEX_FILE = "index"
// the page index, whether it's of the preferred format and the key of a barcode
private const val BARCODE_FIELDS = 3

/**
 * Keeps barcode scans across app restarts, so reopening a document doesn't search all its pages again.
 * The scans live in the cache directory, if the system clears it, documents are just scanned again.
 */
@Singleton
class BarcodeScanStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val root: File get() = File(context.cacheDir, "barcodes")

    /** Returns null if the document wasn't scanned with these settings, or with an older app version. */
    suspend fun load(id: String, settingsKey: String): BarcodeScan? = withContext(Dispatchers.IO) {
        val dir = File(root, id)
        // e.g. the system cleared the cache
        val index = try {
            File(dir, INDEX_FILE).readLines()
        } catch (_: IOException) {
            return@withContext null
        }
        if (index.firstOrNull() != key(settingsKey)) return@withContext null
        val pageCount = index.getOrNull(1)?.toIntOrNull() ?: return@withContext null
        val barcodes = index.drop(2).mapIndexed { position, line ->
            val (pageIndex, preferred, key) = line.split(' ', limit = BARCODE_FIELDS)
                .takeIf { it.size == BARCODE_FIELDS }
                ?: return@withContext null
            val bitmap = BitmapFactory.decodeFile(File(dir, "$position.png").path) ?: return@withContext null
            PageBarcode(pageIndex.toIntOrNull() ?: return@withContext null, bitmap, key, preferred == "1")
        }
        BarcodeScan(pageCount, barcodes)
    }

    suspend fun save(id: String, settingsKey: String, scan: BarcodeScan): Unit = withContext(Dispatchers.IO) {
        val dir = File(root, id)
        dir.deleteRecursively()
        try {
            dir.mkdirs()
            scan.found.forEachIndexed { position, barcode ->
                File(dir, "$position.png").outputStream().use {
                    if (!barcode.bitmap.compress(Bitmap.CompressFormat.PNG, 0, it)) {
                        throw IOException("Couldn't save a barcode of $id")
                    }
                }
            }
            // written last and renamed into place, so an interrupted save is never loaded
            val index = File(dir, "$INDEX_FILE.tmp")
            index.writeText(
                (
                    listOf(key(settingsKey), scan.pageCount.toString()) +
                        scan.found.map { "${it.pageIndex} ${if (it.preferred) 1 else 0} ${it.key}" }
                    )
                    .joinToString("\n")
            )
            if (!index.renameTo(File(dir, INDEX_FILE))) throw IOException("Couldn't save the barcode scan of $id")
        } catch (_: IOException) {
            // e.g. a full disk, the document is then scanned again next time
            dir.deleteRecursively()
        }
    }

    suspend fun delete(ids: List<String>): Unit = withContext(Dispatchers.IO) {
        ids.forEach { File(root, it).deleteRecursively() }
    }

    /** Deletes the scans of documents that aren't among the [ids]. */
    suspend fun deleteOrphans(ids: Set<String>): Unit = withContext(Dispatchers.IO) {
        root.listFiles { dir -> dir.name !in ids }?.forEach(File::deleteRecursively)
    }

    // app updates can find barcodes that older versions missed
    private fun key(settingsKey: String) = "${BuildConfig.VERSION_CODE}-$settingsKey"
}
