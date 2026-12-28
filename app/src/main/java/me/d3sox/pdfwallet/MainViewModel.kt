package me.d3sox.pdfwallet

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import me.d3sox.pdfwallet.documents.DocumentFilter
import me.d3sox.pdfwallet.documents.DocumentRepository
import me.d3sox.pdfwallet.lock.AppLockTimer
import me.d3sox.pdfwallet.lock.AppLockedRepo
import me.d3sox.pdfwallet.pdfimporter.PdfImportResult
import me.d3sox.pdfwallet.pdfimporter.PdfImporter
import me.d3sox.pdfwallet.pdfimporter.PendingCertificate
import me.d3sox.pdfwallet.settings.AppSettings
import me.d3sox.pdfwallet.settings.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Asks for the password of the document that is being imported, again after a wrong one */
data class PasswordPrompt(val documentName: String, val isWrongPassword: Boolean)

data class MainUiState(
    val settings: AppSettings,
    val isLocked: Boolean,
)

sealed interface MainEvent {
    data class OpenDocument(val id: String, val archived: Boolean) : MainEvent
    data class DocumentsImported(val count: Int) : MainEvent
    data class DocumentsAlreadyImported(val count: Int) : MainEvent
    data class SourceFilesDeleted(val count: Int) : MainEvent
    data class SourceFilesNotDeleted(val count: Int) : MainEvent
    data object ImportFailed : MainEvent
}

@HiltViewModel
class MainViewModel @Inject constructor(
    private val pdfImporter: PdfImporter,
    private val lockedRepo: AppLockedRepo,
    private val documentRepository: DocumentRepository,
    val documentFilter: DocumentFilter,
    private val settingsRepository: SettingsRepository,
    val lockTimer: AppLockTimer,
) : ViewModel() {

    /** null until the settings are loaded */
    val uiState: StateFlow<MainUiState?> = combine(
        settingsRepository.settings,
        lockedRepo.isAppLocked,
        ::MainUiState,
    ).stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _passwordPrompt = MutableStateFlow<PasswordPrompt?>(null)
    val passwordPrompt: StateFlow<PasswordPrompt?> = _passwordPrompt.asStateFlow()

    private val _events = Channel<MainEvent>(Channel.BUFFERED)
    val events: Flow<MainEvent> = _events.receiveAsFlow()

    /** a password, or null when the password dialog was dismissed */
    private val passwords = Channel<String?>(Channel.CONFLATED)

    private val orphansDeleted = viewModelScope.launch { documentRepository.deleteOrphanedFiles() }

    // only accessed on the main thread
    private val importQueue = ArrayDeque<Uri>()
    private var importJob: Job? = null

    fun onFilesSelected(uris: List<Uri>) {
        importQueue += uris
        if (importJob?.isActive != true) {
            importJob = viewModelScope.launch { importQueuedFiles() }
        }
    }

    fun onShortcutOpened(id: String) = viewModelScope.launch {
        val archived = documentRepository.isArchived(id) ?: return@launch
        // make sure the document is part of the visible documents
        documentFilter.show(archive = archived)
        _events.send(MainEvent.OpenDocument(id, archived))
    }

    /** Archives documents when their archive date is reached and removes reminders when their day is over. */
    suspend fun handlePassedDates(): Unit = coroutineScope {
        launch { documentRepository.archiveWhenDue() }
        launch { documentRepository.removePassedReminders() }
    }

    fun onPasswordEntered(password: String) {
        passwords.trySend(password)
    }

    fun onPasswordDialogDismissed() {
        passwords.trySend(null)
    }

    fun onAuthenticated() {
        lockedRepo.unlockApp()
    }

    /** e.g. the device's screen lock was removed, then authenticating is impossible */
    fun onAuthenticationDisabled() = viewModelScope.launch {
        settingsRepository.update { it.copy(requireAuthentication = false) }
        lockedRepo.unlockApp()
    }

    private suspend fun importQueuedFiles() {
        val results = mutableListOf<ImportResult>()
        var deleted = 0
        var notDeleted = 0
        while (importQueue.isNotEmpty()) {
            val uri = importQueue.removeFirst()
            val result = importFile(uri)
            results += result
            // a duplicate's document is in the app as well, but only without its password
            val isInApp = result is ImportResult.Stored && !result.decrypted
            if (isInApp && settingsRepository.settings.first().deleteImportedFiles) {
                if (pdfImporter.deleteSourceFile(uri)) deleted++ else notDeleted++
            }
        }
        val imported = results.filterIsInstance<ImportResult.Imported>().map { it.id }
        val duplicates = results.filterIsInstance<ImportResult.Duplicate>().map { it.existingId }
        // not suspending, so files selected meanwhile can't end up in the queue of a finished job
        // a single file opens its document, even if it was already imported
        val event = (imported + duplicates).distinct().singleOrNull()
            ?.let { MainEvent.OpenDocument(it, archived = false) }
            ?: imported.takeIf { it.isNotEmpty() }?.let { MainEvent.DocumentsImported(it.size) }
        if (event != null) {
            // make sure the documents are part of the visible documents, adding them took them out of the archive
            documentFilter.show(archive = false)
            _events.trySend(event)
        }
        // one message each for the whole batch, after the documents are shown
        if (duplicates.isNotEmpty()) _events.trySend(MainEvent.DocumentsAlreadyImported(duplicates.size))
        if (deleted > 0) _events.trySend(MainEvent.SourceFilesDeleted(deleted))
        if (notDeleted > 0) _events.trySend(MainEvent.SourceFilesNotDeleted(notDeleted))
        if (ImportResult.Failed in results) _events.trySend(MainEvent.ImportFailed)
    }

    private sealed interface ImportResult {
        /** the document is in the app */
        sealed interface Stored : ImportResult {
            /** the app only keeps a copy without the password */
            val decrypted: Boolean
        }
        /** the file was opened, but isn't a document yet */
        data class Opened(val decrypted: Boolean) : ImportResult

        data class Imported(val id: String, override val decrypted: Boolean) : Stored
        data class Duplicate(val existingId: String, override val decrypted: Boolean) : Stored
        data object Failed : ImportResult
        /** e.g. the password dialog was dismissed */
        data object Skipped : ImportResult
    }

    /**
     * Imports a single file, asking for its password if needed.
     */
    @Suppress("ReturnCount")
    private suspend fun importFile(uri: Uri): ImportResult {
        // files are only imported once the app is unlocked
        lockedRepo.isAppLocked.first { !it }
        // the file of a document that is being imported would otherwise look orphaned
        orphansDeleted.join()
        // e.g. a second tap on OK for the previous file
        passwords.tryReceive()
        val pending = pdfImporter.preparePendingFile(uri) ?: return ImportResult.Failed
        val result = try {
            openFile(pending)
        } catch (e: CancellationException) {
            // the app was left meanwhile
            pdfImporter.deletePendingFile(pending)
            throw e
        }
        if (result !is ImportResult.Opened) {
            pdfImporter.deletePendingFile(pending)
            return result
        }
        return documentRepository.add(pending)
            ?.let { ImportResult.Duplicate(it, result.decrypted) }
            ?: ImportResult.Imported(pending.fileName, result.decrypted)
    }

    /** Asks for the password until the file opens. */
    @Suppress("ReturnCount")
    private suspend fun openFile(pending: PendingCertificate): ImportResult {
        var password: String? = null
        while (true) {
            val result = pdfImporter.importPendingFile(pending, password)
            _passwordPrompt.value = (result as? PdfImportResult.PasswordRequired)
                ?.let { PasswordPrompt(pending.documentName, isWrongPassword = password != null) }
            when (result) {
                PdfImportResult.Success -> return ImportResult.Opened(decrypted = password != null)
                PdfImportResult.ParsingError -> return ImportResult.Failed
                PdfImportResult.PasswordRequired -> password = passwords.receive() ?: run {
                    _passwordPrompt.value = null
                    return ImportResult.Skipped
                }
            }
        }
    }
}
