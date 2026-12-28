package me.d3sox.pdfwallet.documents

import android.content.Context
import me.d3sox.pdfwallet.R
import me.d3sox.pdfwallet.coroutines.dispatcher.di.IoDispatcher
import me.d3sox.pdfwallet.db.Certificate
import me.d3sox.pdfwallet.db.CertificateDao
import me.d3sox.pdfwallet.db.Tag
import me.d3sox.pdfwallet.db.TagDao
import me.d3sox.pdfwallet.pdfimporter.PendingCertificate
import me.d3sox.pdfwallet.render.BarcodeScanStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoField.MINUTE_OF_DAY
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
@Suppress("TooManyFunctions")
class DocumentRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    @IoDispatcher private val dispatcher: CoroutineDispatcher,
    private val certificateDao: CertificateDao,
    private val tagDao: TagDao,
    private val scanStore: BarcodeScanStore,
) {
    val documents: Flow<List<Document>> = certificateDao.getAllWithTags()
        .map { list ->
            list.map {
                Document(
                    id = it.certificate.id,
                    name = displayName(it.certificate.name),
                    importedAt = it.certificate.importedAt,
                    position = it.certificate.position,
                    sizeBytes = file(it.certificate.id).length(),
                    tags = it.tags.sortedWith(compareByName(Tag::name)),
                    archived = it.certificate.archived,
                    archiveAt = it.certificate.archiveAt,
                    note = it.certificate.note,
                    reminder = it.certificate.reminderDate?.let { date ->
                        val time = it.certificate.reminderTime?.toLong()
                        Reminder(LocalDate.ofEpochDay(date), time?.let { LocalTime.MIN.with(MINUTE_OF_DAY, time) })
                    },
                    chosenBarcodes = barcodeKeys(it.certificate.chosenBarcodes),
                )
            }
        }
        .flowOn(dispatcher)

    val tags: Flow<List<Tag>> = tagDao.getAll().map { it.sortedWith(compareByName(Tag::name)) }

    fun file(id: String): File = File(context.filesDir, id)

    private val orphanCleanup = Mutex()
    private var orphansDeleted = false

    /**
     * Deletes the files that the app left behind when it was stopped while importing, decrypting or restoring
     * documents. Runs once per process, and callers wait for it before they write documents.
     */
    suspend fun deleteOrphanedFiles() = orphanCleanup.withLock {
        if (orphansDeleted) return@withLock
        val ids = certificateDao.ids().toSet()
        withContext(dispatcher) {
            context.filesDir.listFiles { file -> file.name.endsWith(".pdf") && file.name !in ids }
                ?.forEach(File::delete)
            // the decrypted content of a backup
            context.cacheDir.listFiles { file -> file.name.startsWith("restore") && file.name.endsWith(".zip") }
                ?.forEach(File::delete)
        }
        scanStore.deleteOrphans(ids)
        orphansDeleted = true
    }

    /**
     * Adds the document at the top of the manual order, unless one with the same content is already there,
     * e.g. when a ticket is shared twice.
     * Then the file of the pending document is deleted, the existing one is taken out of the archive
     * and its id is returned.
     */
    suspend fun add(pending: PendingCertificate): String? {
        val file = file(pending.fileName)
        val duplicate = findDuplicate(file, certificateDao.ids())
        if (duplicate == null) {
            certificateDao.insert(
                Certificate(
                    id = pending.fileName,
                    name = pending.documentName,
                    importedAt = System.currentTimeMillis(),
                    position = (certificateDao.minPosition() ?: 0) - 1,
                )
            )
        } else {
            withContext(dispatcher) { file.delete() }
            certificateDao.unarchive(listOf(duplicate))
        }
        return duplicate
    }

    /** The first of the documents with the [ids] that has the same content as [file], or null if none has */
    suspend fun findDuplicate(file: File, ids: Collection<String>): String? = withContext(dispatcher) {
        val digest by lazy { file.sha256() }
        ids.firstOrNull { file(it).length() == file.length() && file(it).sha256().contentEquals(digest) }
    }

    /** null if there is no such document */
    suspend fun name(id: String): String? = certificateDao.name(id)?.let(::displayName)

    // e.g. a file named ".pdf"
    private fun displayName(name: String) = name.ifBlank { context.getString(R.string.untitled_document) }

    /** null if there is no such document */
    suspend fun isArchived(id: String): Boolean? = certificateDao.isArchived(id)

    suspend fun rename(id: String, name: String) = certificateDao.updateName(id, name)

    suspend fun setNote(id: String, note: String) = certificateDao.updateNote(id, note)

    suspend fun chosenBarcodes(id: String): Set<String> = barcodeKeys(certificateDao.chosenBarcodes(id).orEmpty())

    private fun barcodeKeys(lines: String) = lines.lines().filter(String::isNotEmpty).toSet()

    /** empty to show the preferred barcodes */
    suspend fun chooseBarcodes(id: String, keys: Set<String>) =
        certificateDao.updateChosenBarcodes(id, keys.joinToString("\n"))

    /** @see CertificateDao.reorder */
    suspend fun reorder(ids: List<String>) = certificateDao.reorder(ids)

    /** Also cancels their automatic archiving and reminders */
    suspend fun archive(ids: List<String>) = certificateDao.archive(ids)

    suspend fun unarchive(ids: List<String>) = certificateDao.unarchive(ids)

    /** [archiveAt] in epoch millis, or null to keep the document */
    suspend fun setArchiveAt(id: String, archiveAt: Long?) = certificateDao.setArchiveAt(id, archiveAt)

    /** null to remove it */
    suspend fun setReminder(id: String, reminder: Reminder?) =
        certificateDao.setReminder(id, reminder?.date?.toEpochDay(), reminder?.time?.get(MINUTE_OF_DAY))

    /**
     * Removes the reminders whose day is over, and then each one when its day ends, until cancelled.
     * Until then, documents show their reminder and are sorted by it, e.g. on the day of an event.
     * They stay a bit longer, as one late in the evening may only be shown after midnight.
     */
    suspend fun removePassedReminders() = certificateDao.firstReminderDate().collectLatest { epochDay ->
        val date = LocalDate.ofEpochDay(epochDay ?: return@collectLatest)
        fun remaining() = date.plusDays(1).startMillis(ZoneId.systemDefault()) + REMINDER_TOLERANCE_MILLIS -
            System.currentTimeMillis()
        // delay follows the uptime, and the time zone can change meanwhile
        while (remaining() > 0) delay(remaining())
        certificateDao.removeRemindersBefore(epochDay + 1)
    }

    /**
     * Archives the documents whose archive date has passed, and then each one when its date is reached,
     * until cancelled.
     */
    suspend fun archiveWhenDue() = certificateDao.nextArchiveAt().collectLatest { archiveAt ->
        archiveAt ?: return@collectLatest
        // delay follows the uptime, which can fall behind the wall clock, and archiving nothing wouldn't wait again
        while (System.currentTimeMillis() < archiveAt) delay(archiveAt - System.currentTimeMillis())
        certificateDao.archiveDue(System.currentTimeMillis())
    }

    suspend fun delete(ids: List<String>) {
        certificateDao.delete(ids)
        withContext(dispatcher) {
            ids.forEach { file(it).delete() }
        }
        scanStore.delete(ids)
    }

    suspend fun updateTags(ids: List<String>, addedTagIds: Set<Long>, removedTagIds: Set<Long>) =
        tagDao.updateTags(ids, addedTagIds, removedTagIds)

    suspend fun createTag(name: String, icon: String? = null): Long = tagDao.insert(Tag(name = name, icon = icon))

    suspend fun updateTag(tag: Tag) = tagDao.update(tag)

    suspend fun deleteTag(id: Long) = tagDao.delete(id)
}

private fun File.sha256(): ByteArray {
    val digest = MessageDigest.getInstance("SHA-256")
    inputStream().use { input ->
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
    }
    return digest.digest()
}
