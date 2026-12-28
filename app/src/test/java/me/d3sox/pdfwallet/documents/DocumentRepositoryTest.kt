package me.d3sox.pdfwallet.documents

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.d3sox.pdfwallet.coroutines.dispatcher.di.CoroutineDispatchersModule
import me.d3sox.pdfwallet.db.Tag
import me.d3sox.pdfwallet.db.di.DatabaseModule
import me.d3sox.pdfwallet.documents.tags.TagIcon
import me.d3sox.pdfwallet.documents.tags.tagIcon
import me.d3sox.pdfwallet.pdfimporter.PendingCertificate
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dagger.hilt.android.testing.UninstallModules
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import javax.inject.Inject

// 2100-01-01
private const val FUTURE = 4_102_444_800_000L

@HiltAndroidTest
@UninstallModules(DatabaseModule::class, CoroutineDispatchersModule::class)
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class)
class DocumentRepositoryTest {

    @get:Rule
    val hiltRule = HiltAndroidRule(this)

    @Inject lateinit var repository: DocumentRepository
    @Inject @ApplicationContext lateinit var context: Context

    @Before
    fun setUp() {
        hiltRule.inject()
    }

    private suspend fun addDocument(id: String, name: String = id) {
        repository.file(id).writeText("content of $id")
        repository.add(PendingCertificate(fileName = id, documentName = name))
    }

    @Test
    fun add_exposesNameAndFileSize() = runTest {
        addDocument("a.pdf", name = "Ticket")

        val document = repository.documents.first().single()
        document.name shouldBe "Ticket"
        document.sizeBytes shouldBe "content of a.pdf".length.toLong()
        repository.isArchived("a.pdf") shouldBe false
        repository.isArchived("b.pdf") shouldBe null
    }

    @Test
    fun add_namesDocumentsWithoutAFileName() = runTest {
        // e.g. imported from a file named ".pdf", which shortcuts couldn't use as their label
        addDocument("a.pdf", name = "")

        repository.documents.first().single().name shouldBe "Untitled document"
    }

    @Test
    fun deleteOrphanedFiles_keepsOnlyTheFilesOfDocuments() = runTest {
        addDocument("a.pdf")
        // e.g. left behind when the app was stopped while importing or restoring
        val orphan = repository.file("b.pdf").apply { writeText("orphan") }
        val restore = File(context.cacheDir, "restore123.zip").apply { writeText("decrypted backup") }

        repository.deleteOrphanedFiles()

        repository.file("a.pdf").exists() shouldBe true
        orphan.exists() shouldBe false
        restore.exists() shouldBe false
    }

    @Test
    fun archive_cancelsTheArchiveDateAndReminderAndUnarchiveBringsTheDocumentBack() = runTest {
        addDocument("a.pdf")
        repository.setArchiveAt("a.pdf", FUTURE)
        val reminder = Reminder(LocalDate.of(2030, 5, 1), LocalTime.of(19, 30))
        repository.setReminder("a.pdf", reminder)
        repository.documents.first().single().let {
            it.archiveAt shouldBe FUTURE
            it.reminder shouldBe reminder
        }

        repository.archive(listOf("a.pdf"))
        repository.documents.first().single().let {
            it.archived shouldBe true
            it.archiveAt shouldBe null
            it.reminder shouldBe null
        }

        repository.unarchive(listOf("a.pdf"))
        repository.documents.first().single().archived shouldBe false
    }

    @Test
    fun removePassedReminders_keepsRemindersUntilTheirDayIsOver() = runTest {
        addDocument("yesterday.pdf")
        addDocument("today.pdf")
        // its time has passed, but not its day
        val today = Reminder(LocalDate.now(), LocalTime.MIN)
        repository.setReminder("yesterday.pdf", Reminder(LocalDate.now().minusDays(1), LocalTime.of(19, 30)))
        repository.setReminder("today.pdf", today)

        backgroundScope.launch { repository.removePassedReminders() }

        val documents = repository.documents
            .first { documents -> documents.count { it.reminder != null } < 2 }
            .associateBy { it.id }

        documents.getValue("yesterday.pdf").reminder shouldBe null
        documents.getValue("today.pdf").reminder shouldBe today
    }

    @Test
    fun archiveWhenDue_archivesOnlyDocumentsWhoseDateHasPassed() = runTest {
        addDocument("due.pdf")
        addDocument("later.pdf")
        repository.setArchiveAt("due.pdf", System.currentTimeMillis() - 1)
        repository.setArchiveAt("later.pdf", FUTURE)

        backgroundScope.launch { repository.archiveWhenDue() }

        val documents = repository.documents
            .first { list -> list.single { it.id == "due.pdf" }.archived }
            .associateBy { it.id }
        documents.getValue("due.pdf").archiveAt shouldBe null
        documents.getValue("later.pdf").archived shouldBe false
        documents.getValue("later.pdf").archiveAt shouldBe FUTURE
    }

    @Test
    fun add_takesADuplicateOutOfTheArchive() = runTest {
        addDocument("a.pdf")
        repository.archive(listOf("a.pdf"))
        repository.file("new.pdf").writeText("content of a.pdf")

        repository.add(PendingCertificate(fileName = "new.pdf", documentName = "New")) shouldBe "a.pdf"

        repository.documents.first().single().archived shouldBe false
    }

    @Test
    fun add_keepsTheArchiveDateOfADuplicate() = runTest {
        addDocument("a.pdf")
        repository.setArchiveAt("a.pdf", FUTURE)
        repository.file("new.pdf").writeText("content of a.pdf")

        repository.add(PendingCertificate(fileName = "new.pdf", documentName = "New"))

        repository.documents.first().single().archiveAt shouldBe FUTURE
    }

    @Test
    fun add_putsNewDocumentsAtTheTopOfTheManualOrder() = runTest {
        listOf("a.pdf", "b.pdf", "c.pdf").forEach { addDocument(it) }

        repository.documents.first().map { it.id } shouldContainExactly listOf("c.pdf", "b.pdf", "a.pdf")
    }

    @Test
    fun reorder_keepsThePlacesOfTheOtherDocuments() = runTest {
        listOf("a.pdf", "b.pdf", "c.pdf", "d.pdf").forEach { addDocument(it) }

        // only some documents are shown, e.g. because of a filter
        repository.reorder(listOf("b.pdf", "d.pdf"))

        repository.documents.first().map { it.id } shouldContainExactly listOf("b.pdf", "c.pdf", "d.pdf", "a.pdf")
    }

    @Test
    fun add_skipsADocumentWithTheSameContent() = runTest {
        addDocument("a.pdf")
        addDocument("b.pdf")
        repository.file("new.pdf").writeText("content of b.pdf")

        repository.add(PendingCertificate(fileName = "new.pdf", documentName = "New")) shouldBe "b.pdf"

        repository.documents.first().map { it.id } shouldContainExactlyInAnyOrder listOf("a.pdf", "b.pdf")
        repository.file("new.pdf").exists().shouldBeFalse()
    }

    @Test
    fun add_keepsOtherContentOfTheSameSize() = runTest {
        addDocument("a.pdf")
        repository.file("new.pdf").writeText("content of x.pdf")

        repository.add(PendingCertificate(fileName = "new.pdf", documentName = "New")) shouldBe null

        repository.documents.first().map { it.id } shouldContainExactlyInAnyOrder listOf("a.pdf", "new.pdf")
    }

    @Test
    fun rename_changesOnlyTheName() = runTest {
        addDocument("a.pdf", name = "Ticket")

        repository.rename("a.pdf", "Train ticket")

        repository.documents.first().single().name shouldBe "Train ticket"
    }

    @Test
    fun delete_removesDocumentFileAndTagAssignments() = runTest {
        addDocument("a.pdf")
        addDocument("b.pdf")
        val tagId = repository.createTag("Travel")
        repository.setTags("a.pdf", setOf(tagId))

        repository.delete(listOf("a.pdf"))

        repository.documents.first().map { it.id } shouldContainExactly listOf("b.pdf")
        repository.file("a.pdf").exists().shouldBeFalse()
        // the tag itself stays
        repository.tags.first() shouldContainExactly listOf(Tag(tagId, "Travel"))
    }

    @Test
    fun setTags_replacesTheAssignedTags() = runTest {
        addDocument("a.pdf")
        val travel = repository.createTag("Travel")
        val work = repository.createTag("Work")
        repository.setTags("a.pdf", setOf(travel))

        repository.setTags("a.pdf", setOf(work))

        repository.documents.first().single().tags shouldContainExactly listOf(Tag(work, "Work"))
    }

    @Test
    fun updateTag_setsAndClearsTheIcon() = runTest {
        val tagId = repository.createTag("Travel")

        repository.updateTag(Tag(tagId, "Travel", TagIcon.TRAIN.name))
        repository.tags.first().single().tagIcon shouldBe TagIcon.TRAIN

        repository.updateTag(Tag(tagId, "Travel"))
        repository.tags.first().single().tagIcon shouldBe null
    }

    @Test
    fun createTag_ignoresDuplicateNames() = runTest {
        repository.createTag("Travel")

        repository.createTag("Travel") shouldBe -1L

        repository.tags.first().map { it.name } shouldContainExactly listOf("Travel")
    }

    @Test
    fun updateTags_preservesMixedTagsAndUnselectedDocuments() = runTest {
        listOf("a.pdf", "b.pdf", "c.pdf").forEach { addDocument(it) }
        val travel = repository.createTag("Travel")
        val work = repository.createTag("Work")
        val ticket = repository.createTag("Ticket")
        repository.setTags("a.pdf", setOf(travel, work))
        repository.setTags("b.pdf", setOf(work))
        repository.setTags("c.pdf", setOf(work))

        repository.updateTags(listOf("a.pdf", "b.pdf"), addedTagIds = setOf(ticket), removedTagIds = setOf(work))

        val documents = repository.documents.first().associateBy { it.id }
        documents.getValue("a.pdf").tags.map { it.id }.toSet() shouldBe setOf(travel, ticket)
        documents.getValue("b.pdf").tags.map { it.id } shouldContainExactly listOf(ticket)
        documents.getValue("c.pdf").tags.map { it.id } shouldContainExactly listOf(work)

        // Re-applying an assignment must not create duplicate tag links.
        repository.updateTags(listOf("a.pdf", "b.pdf"), addedTagIds = setOf(ticket), removedTagIds = emptySet())
        repository.documents.first().first { it.id == "b.pdf" }.tags.map { it.id } shouldContainExactly listOf(ticket)
    }

    @Test
    fun delete_removesOnlySelectedDocuments() = runTest {
        listOf("a.pdf", "b.pdf", "c.pdf").forEach { addDocument(it) }

        repository.delete(listOf("a.pdf", "c.pdf"))

        repository.documents.first().map { it.id } shouldContainExactly listOf("b.pdf")
        repository.file("a.pdf").exists().shouldBeFalse()
        repository.file("c.pdf").exists().shouldBeFalse()
        repository.file("b.pdf").exists() shouldBe true
    }

    @Test
    fun updateTag_keepsNamesUnique() = runTest {
        val travel = repository.createTag("Travel")
        repository.createTag("Work")

        repository.updateTag(Tag(travel, "Work"))

        repository.tags.first().map { it.name } shouldContainExactly listOf("Travel", "Work")
    }

    @Test
    fun deleteTag_removesItFromDocuments() = runTest {
        addDocument("a.pdf")
        val travel = repository.createTag("Travel")
        repository.setTags("a.pdf", setOf(travel))

        repository.deleteTag(travel)

        repository.documents.first().single().tags.shouldBeEmpty()
    }
}
