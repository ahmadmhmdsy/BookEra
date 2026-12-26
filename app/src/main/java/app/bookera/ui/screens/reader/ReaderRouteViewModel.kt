package app.bookera.ui.screens.reader

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.bookera.core.contracts.BookSource
import app.bookera.data.repository.AnnotationRepository
import app.bookera.data.repository.LibraryRepository
import app.bookera.data.repository.ReaderRouteRepository
import app.bookera.domain.model.LibraryBook
import app.bookera.domain.reader.EpubProbeOutcome
import app.bookera.domain.reader.ReaderRoute
import app.bookera.domain.reader.ReaderRouteDecision
import app.bookera.domain.reader.ReaderRoutePolicy
import app.bookera.engines.readium.EpubComplexityProbe
import app.bookera.ui.navigation.TransientReaderBook
import app.bookera.ui.toLibraryBook
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

sealed interface ReaderRouteUiState {
    data object Loading : ReaderRouteUiState
    data class Ready(
        val route: ReaderRoute,
        val book: LibraryBook,
        val transientBook: TransientReaderBook?
    ) : ReaderRouteUiState
    data class Error(val message: String?) : ReaderRouteUiState
}

/**
 * Resolves which reader opens a book, persisting the choice when the book is complex or already
 * has saved state. The route is decided once per book so Readium and BookEra positions never mix.
 */
class ReaderRouteViewModel(
    private val fileHash: String,
    private val transientBook: TransientReaderBook?,
    private val libraryRepository: LibraryRepository,
    private val annotationRepository: AnnotationRepository,
    private val readerRouteRepository: ReaderRouteRepository,
    private val probe: suspend (BookSource) -> EpubProbeOutcome
) : ViewModel() {

    private val _uiState = MutableStateFlow<ReaderRouteUiState>(ReaderRouteUiState.Loading)
    val uiState: StateFlow<ReaderRouteUiState> = _uiState.asStateFlow()

    init {
        resolve()
    }

    fun retry() = resolve()

    private fun resolve() {
        _uiState.value = ReaderRouteUiState.Loading
        viewModelScope.launch {
            try {
                val transient = transientBook
                val book = transient?.toLibraryBook()
                    ?: libraryRepository.observeBooksByFileHash(fileHash).first()
                        .firstOrNull { !it.isInTrash }
                if (book == null) {
                    _uiState.value = ReaderRouteUiState.Error(null)
                    return@launch
                }
                val persisted = readerRouteRepository.getRoute(fileHash)
                val hasSavedState = hasSavedState()
                val first = ReaderRoutePolicy.decide(
                    format = book.format,
                    persisted = persisted,
                    hasSavedState = hasSavedState,
                    probe = null
                )
                val decision = when (first) {
                    is ReaderRouteDecision.Use -> first
                    ReaderRouteDecision.ProbeNeeded -> {
                        val outcome = probe(
                            BookSource(
                                uri = book.uri,
                                fileHash = fileHash,
                                format = book.format,
                                displayName = book.displayName
                            )
                        )
                        ReaderRoutePolicy.decide(
                            format = book.format,
                            persisted = persisted,
                            hasSavedState = hasSavedState,
                            probe = outcome
                        ) as ReaderRouteDecision.Use
                    }
                }
                if (decision.persist) {
                    readerRouteRepository.saveRoute(fileHash, decision.route)
                }
                _uiState.value = ReaderRouteUiState.Ready(
                    route = decision.route,
                    book = book,
                    transientBook = transient
                )
            } catch (err: kotlinx.coroutines.CancellationException) {
                throw err
            } catch (err: Throwable) {
                _uiState.value = ReaderRouteUiState.Error(err.message)
            }
        }
    }

    private suspend fun hasSavedState(): Boolean {
        if (libraryRepository.getReadingProgress(fileHash) != null) return true
        return annotationRepository.getAnnotationsForBook(fileHash).isNotEmpty()
    }

    class Factory(
        private val fileHash: String,
        private val transientBook: TransientReaderBook?,
        private val appContext: Context,
        private val libraryRepository: LibraryRepository,
        private val annotationRepository: AnnotationRepository,
        private val readerRouteRepository: ReaderRouteRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            val probe = EpubComplexityProbe(appContext)
            return ReaderRouteViewModel(
                fileHash = fileHash,
                transientBook = transientBook,
                libraryRepository = libraryRepository,
                annotationRepository = annotationRepository,
                readerRouteRepository = readerRouteRepository,
                probe = { source -> probe.probe(source) }
            ) as T
        }
    }
}
