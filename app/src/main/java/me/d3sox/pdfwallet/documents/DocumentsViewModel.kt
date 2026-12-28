package me.d3sox.pdfwallet.documents

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import me.d3sox.pdfwallet.lock.AppLockedRepo
import me.d3sox.pdfwallet.render.DocumentRenderer
import me.d3sox.pdfwallet.settings.DocumentLayout
import me.d3sox.pdfwallet.settings.SettingsRepository
import me.d3sox.pdfwallet.settings.SortOrder
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel(assistedFactory = DocumentsViewModel.Factory::class)
class DocumentsViewModel @AssistedInject constructor(
    @Assisted archive: Boolean,
    private val filter: DocumentFilter,
    private val settingsRepository: SettingsRepository,
    private val lockedRepo: AppLockedRepo,
    private val renderer: DocumentRenderer,
    val editor: DocumentEditor,
) : ViewModel() {

    /** null while loading */
    val documentList: StateFlow<DocumentList?> = filter.documentList(archive)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    val query: StateFlow<String?> = filter.query

    fun onQueryChange(query: String?) = filter.setQuery(query)

    fun onToggleTag(id: Long) = filter.toggleTag(id)

    fun onClearFilters() = filter.clear()

    fun onSortOrderSelected(sortOrder: SortOrder) = viewModelScope.launch {
        settingsRepository.update { it.copy(sortOrder = sortOrder) }
    }

    fun onManualSortExplained() = viewModelScope.launch {
        settingsRepository.update { it.copy(manualSortExplained = true) }
    }

    fun onToggleLayout() = viewModelScope.launch {
        settingsRepository.update {
            val layout = if (it.documentLayout == DocumentLayout.GRID) DocumentLayout.LIST else DocumentLayout.GRID
            it.copy(documentLayout = layout)
        }
    }

    fun onLock() = lockedRepo.lockApp()

    suspend fun thumbnail(id: String): Bitmap? = renderer.thumbnail(id)

    fun cachedThumbnail(id: String): Bitmap? = renderer.cachedThumbnail(id)

    @AssistedFactory
    interface Factory {
        fun create(archive: Boolean): DocumentsViewModel
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
