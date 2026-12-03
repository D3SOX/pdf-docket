package me.d3sox.pdfwallet.documents

import android.content.Context
import me.d3sox.pdfwallet.db.Tag
import me.d3sox.pdfwallet.di.ApplicationScope
import me.d3sox.pdfwallet.documents.tags.TagIcon
import me.d3sox.pdfwallet.settings.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Document and tag modifications, shared by the list and the detail screen.
 */
@Suppress("TooManyFunctions")
class DocumentEditor @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: DocumentRepository,
    private val settingsRepository: SettingsRepository,
    @ApplicationScope private val scope: CoroutineScope,
) {
    fun rename(id: String, name: String) = scope.launch {
        repository.rename(id, name)
        context.renameShortcut(id, name)
    }

    fun setNote(id: String, note: String) = scope.launch { repository.setNote(id, note) }

    /** empty to show the preferred barcodes */
    fun chooseBarcodes(id: String, keys: Set<String>) = scope.launch { repository.chooseBarcodes(id, keys) }

    /** [id] of the document for the Quick Settings tile, or null for none */
    fun setQuickSettingsDocument(id: String?) = scope.launch {
        settingsRepository.update { it.copy(quickSettingsDocumentId = id) }
    }

    fun reorder(ids: List<String>) = scope.launch { repository.reorder(ids) }

    fun delete(ids: List<String>) = scope.launch {
        repository.delete(ids)
        context.disableShortcuts(ids)
    }

    fun setArchived(ids: List<String>, archived: Boolean) = scope.launch {
        if (archived) repository.archive(ids) else repository.unarchive(ids)
    }

    /** [archiveAt] in epoch millis, or null to keep the document */
    fun setArchiveAt(id: String, archiveAt: Long?) = scope.launch { repository.setArchiveAt(id, archiveAt) }

    /** null to remove it */
    fun setReminder(id: String, reminder: Reminder?) = scope.launch { repository.setReminder(id, reminder) }

    fun setTags(id: String, tagIds: Set<Long>) = scope.launch { repository.setTags(id, tagIds) }

    fun updateTags(ids: List<String>, addedTagIds: Set<Long>, removedTagIds: Set<Long>) = scope.launch {
        repository.updateTags(ids, addedTagIds, removedTagIds)
    }

    fun createTag(name: String, icon: TagIcon?, assignTo: Document? = null) = scope.launch {
        val tagId = repository.createTag(name, icon?.name)
        // only adds the tag, the document's tags may have changed since
        if (assignTo != null && tagId > 0) repository.updateTags(listOf(assignTo.id), setOf(tagId), emptySet())
    }

    fun updateTag(tag: Tag, name: String, icon: TagIcon?) = scope.launch {
        repository.updateTag(tag.copy(name = name, icon = icon?.name))
    }

    fun deleteTag(id: Long) = scope.launch { repository.deleteTag(id) }
}
