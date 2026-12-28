package me.d3sox.pdfwallet.backup

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.room.withTransaction
import me.d3sox.pdfwallet.coroutines.dispatcher.di.IoDispatcher
import me.d3sox.pdfwallet.db.AppDatabase
import me.d3sox.pdfwallet.db.Certificate
import me.d3sox.pdfwallet.db.CertificateDao
import me.d3sox.pdfwallet.db.CertificateTagCrossRef
import me.d3sox.pdfwallet.db.Tag
import me.d3sox.pdfwallet.db.TagDao
import me.d3sox.pdfwallet.documents.Document
import me.d3sox.pdfwallet.documents.DocumentRepository
import me.d3sox.pdfwallet.documents.enableShortcut
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoField.MINUTE_OF_DAY
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

private const val METADATA_ENTRY = "backup.json"
private const val DOCUMENTS_DIRECTORY = "documents/"
// the names of imported files, which also keeps entries from writing outside of the app's files
private val DOCUMENT_ID = Regex("[0-9a-f-]+\\.pdf")

/**
 * Backups are encrypted ZIP files with the PDFs and a JSON file with their names, import dates, tags,
 * whether and when they get archived, notes and reminders, listed in the manual sort order.
 * Tag icons are stored separately, so older versions can still restore newer backups.
 */
@Singleton
class BackupRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    @IoDispatcher private val dispatcher: CoroutineDispatcher,
    private val documentRepository: DocumentRepository,
    private val database: AppDatabase,
    private val certificateDao: CertificateDao,
    private val tagDao: TagDao,
) {

    private val restores = Mutex()

    suspend fun export(uri: Uri, password: String): Unit = withContext(dispatcher) {
        // e.g. a file that was deleted outside of the app, which would otherwise fail the whole backup
        val documents = documentRepository.documents.first().filter { documentRepository.file(it.id).exists() }
        val tags = documentRepository.tags.first()
        // truncates an existing file, its old end would otherwise break the authentication tag.
        // An existing backup that can't be opened is kept
        val output = context.contentResolver.openOutputStream(uri, "wt") ?: throw FileNotFoundException(uri.toString())
        try {
            output.use {
                ZipOutputStream(BackupCipher.encrypt(it.buffered(), password)).use { zip ->
                    zip.putNextEntry(ZipEntry(METADATA_ENTRY))
                    zip.write(metadata(documents, tags).toString().toByteArray())
                    zip.closeEntry()
                    documents.forEach { document ->
                        zip.putNextEntry(ZipEntry(DOCUMENTS_DIRECTORY + document.id))
                        documentRepository.file(document.id).inputStream().use { file -> file.copyTo(zip) }
                        zip.closeEntry()
                    }
                }
            }
        } catch (e: IOException) {
            // it's already truncated and can't be restored
            runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
            throw e
        }
    }

    /**
     * Adds the documents of the backup that aren't in the app yet, in their order below the existing ones.
     * Documents that were imported again after the backup was created count as being in the app.
     * Returns how many were added.
     *
     * @throws NotABackupException if the file isn't a backup
     * @throws NewerBackupException if the backup needs a newer version of the app
     * @throws org.bouncycastle.crypto.io.InvalidCipherTextIOException if the password is wrong
     */
    // one at a time, two would write the same files
    suspend fun restore(uri: Uri, password: String): Int = restores.withLock { decryptAndRestore(uri, password) }

    // opening a document from outside closes the settings, which would otherwise stop halfway
    private suspend fun decryptAndRestore(uri: Uri, password: String): Int = withContext(dispatcher + NonCancellable) {
        // it would delete the files restored meanwhile
        documentRepository.deleteOrphanedFiles()
        // the content can only be trusted once it was decrypted completely
        val decrypted = File.createTempFile("restore", ".zip", context.cacheDir)
        try {
            val input = context.contentResolver.openInputStream(uri) ?: throw FileNotFoundException(uri.toString())
            input.use {
                BackupCipher.decrypt(it.buffered(), password).use { content ->
                    decrypted.outputStream().use { file -> content.copyTo(file) }
                }
            }
            ZipFile(decrypted).use { restore(it) }
        } finally {
            decrypted.delete()
        }
    }

    private suspend fun restore(zip: ZipFile): Int {
        val metadata = zip.getEntry(METADATA_ENTRY)
            ?.let { entry -> zip.getInputStream(entry).use { JSONObject(it.reader().readText()) } }
            ?: throw NotABackupException()
        // added in 1.5.0
        val tagIcons = metadata.optJSONObject("tagIcons")
        metadata.getJSONArray("tags").strings().forEach { name ->
            tagDao.insert(Tag(name = name, icon = tagIcons?.optString(name)?.takeIf { it.isNotEmpty() }))
        }
        val tagIds = tagDao.getAll().first().associate { it.name to it.id }

        var restored = 0
        var position = (certificateDao.maxPosition() ?: -1) + 1
        val documents = metadata.getJSONArray("documents").objects()
        // documents of the backup are recognized by their ids, so it may contain several with the same content
        val otherIds = certificateDao.ids() - documents.map { it.getString("id") }.toSet()
        documents.forEach { json ->
            if (restore(zip, json, position, tagIds, otherIds)) {
                // the ones on the home screen were greyed out when the document was deleted
                val id = json.getString("id")
                documentRepository.name(id)?.let { context.enableShortcut(id, it) }
                position++
                restored++
            }
        }
        return restored
    }

    /**
     * Returns false if the document isn't in the backup or still in the app, also as one of the documents
     * with the [otherIds], which aren't from the backup.
     */
    @Suppress("TooGenericExceptionCaught")
    private suspend fun restore(
        zip: ZipFile,
        json: JSONObject,
        position: Int,
        tagIds: Map<String, Long>,
        otherIds: List<String>,
    ): Boolean {
        val id = json.getString("id")
        val entry = zip.getEntry(DOCUMENTS_DIRECTORY + id)
        if (!DOCUMENT_ID.matches(id) || entry == null || certificateDao.exists(id)) return false
        val file = documentRepository.file(id)
        try {
            zip.getInputStream(entry).use { input -> file.outputStream().use { input.copyTo(it) } }
            val isNew = documentRepository.findDuplicate(file, otherIds) == null
            if (isNew) insert(id, json, position, tagIds) else file.delete()
            return isNew
        } catch (e: Exception) {
            // the file of a document that isn't in the app
            file.delete()
            throw e
        }
    }

    private suspend fun insert(id: String, json: JSONObject, position: Int, tagIds: Map<String, Long>) {
        // a document restored without its tags would be skipped when restoring again
        database.withTransaction {
            certificateDao.insert(
                Certificate(
                    id = id,
                    name = json.getString("name"),
                    importedAt = json.getLong("importedAt"),
                    position = position,
                    // added in 1.9.0
                    archived = json.optBoolean("archived"),
                    archiveAt = json.takeIf { it.has("archiveAt") }?.getLong("archiveAt"),
                    // added in 1.12.0
                    note = json.optString("note"),
                    // added in 1.14.0
                    reminderDate = json.optString("reminderDate").takeIf { it.isNotEmpty() }
                        ?.let { LocalDate.parse(it).toEpochDay() },
                    reminderTime = json.optString("reminderTime").takeIf { it.isNotEmpty() }
                        ?.let { LocalTime.parse(it).get(MINUTE_OF_DAY) },
                    // added in 1.15.0
                    chosenBarcodes = json.optJSONArray("chosenBarcodes")?.strings().orEmpty().joinToString("\n"),
                )
            )
            tagDao.insertCrossRefs(
                json.getJSONArray("tags").strings().mapNotNull(tagIds::get).map { CertificateTagCrossRef(id, it) }
            )
        }
    }

    private fun metadata(documents: List<Document>, tags: List<Tag>) = JSONObject()
        .put("tags", JSONArray(tags.map { it.name }))
        .put("tagIcons", JSONObject(tags.mapNotNull { tag -> tag.icon?.let { tag.name to it } }.toMap()))
        .put(
            "documents",
            JSONArray(
                documents.map { document ->
                    JSONObject()
                        .put("id", document.id)
                        .put("name", document.name)
                        .put("importedAt", document.importedAt)
                        .put("tags", JSONArray(document.tags.map { it.name }))
                        .put("archived", document.archived)
                        .putOpt("archiveAt", document.archiveAt)
                        .put("note", document.note)
                        .putOpt("reminderDate", document.reminder?.date?.toString())
                        .putOpt("reminderTime", document.reminder?.time?.toString())
                        .put("chosenBarcodes", JSONArray(document.chosenBarcodes.toList()))
                }
            ),
        )
}

private fun JSONArray.strings(): List<String> = (0 until length()).map(::getString)

private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map(::getJSONObject)
