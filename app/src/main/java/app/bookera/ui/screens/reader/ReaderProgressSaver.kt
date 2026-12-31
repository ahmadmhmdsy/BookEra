package app.bookera.ui.screens.reader

import app.bookera.core.contracts.Locator
import app.bookera.data.repository.LibraryRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Saves the reading position: shortly after each move, and at once when the reader is paused. */
internal class ReaderProgressSaver(
    private val session: ReaderSession,
    private val libraryRepository: LibraryRepository,
    private val debounceSaveDelayMs: Long
) {

    private var progressSaveJob: Job? = null
    private var hasPendingProgressSave = false
    private var lastSavedLocator: Locator? = null

    fun onPause() {
        val hadPending = hasPendingProgressSave
        progressSaveJob?.cancel()
        progressSaveJob = null
        val ready = session.uiState.value.contentState as? ReaderContentState.Ready ?: return
        val locator = session.buildCurrentLocator(ready) ?: return
        val book = session.activeBook ?: return
        hasPendingProgressSave = false
        if (!hadPending && locator == lastSavedLocator) return
        lastSavedLocator = locator
        libraryRepository.saveReadingProgressAsync(
            fileHash = book.fileHash,
            locator = locator,
            totalProgression = locator.totalProgression
        )
    }

    fun scheduleProgressSave() {
        hasPendingProgressSave = true
        progressSaveJob?.cancel()
        progressSaveJob = session.scope.launch {
            delay(debounceSaveDelayMs)
            persistProgressNow()
        }
    }

    private suspend fun persistProgressNow() {
        val book = session.activeBook ?: return
        val ready = session.uiState.value.contentState as? ReaderContentState.Ready ?: return
        val locator = session.buildCurrentLocator(ready) ?: return
        hasPendingProgressSave = false
        if (locator == lastSavedLocator) return
        // Set before the write: the next page turn cancels this coroutine but not the write itself. Set
        // afterwards, a return to the place saved before would look already saved and be lost.
        lastSavedLocator = locator
        libraryRepository.saveReadingProgress(
            fileHash = book.fileHash,
            locator = locator,
            totalProgression = locator.totalProgression
        )
    }

    fun cancel() {
        progressSaveJob?.cancel()
    }
}
