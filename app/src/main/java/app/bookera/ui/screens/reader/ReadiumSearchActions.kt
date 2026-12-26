package app.bookera.ui.screens.reader

import app.bookera.core.contracts.Locator
import app.bookera.domain.model.BookAnnotation
import app.bookera.engines.readium.ReadiumAnnotationMapper
import app.bookera.engines.readium.ReadiumLocatorMapper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.search.SearchService
import org.readium.r2.shared.publication.services.search.search
import org.readium.r2.shared.util.Try

/**
 * Search through Readium's search service with the same state transitions as the built-in
 * reader: submit, walk previous/next with wrapping, collapse the panel after a jump, and search
 * the selected passage. Readium returns one locator per occurrence; results are mapped to
 * BookEra locators (href, progression, snippet context) for the shared search panel and the
 * decoration mapper.
 */
@OptIn(ExperimentalReadiumApi::class)
internal class ReadiumSearchActions(
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<ReadiumReaderUiState>,
    private val publicationProvider: () -> Publication?,
    private val fileHash: String,
    private val navigate: (Locator) -> Unit,
    private val maxResults: Int = 100
) {

    private var searchRequestId = 0
    private var searchJob: Job? = null

    private fun newSearchRequest(): Int {
        searchJob?.cancel()
        return ++searchRequestId
    }

    private fun searchOptions(): SearchService.Options = SearchService.Options(
        caseSensitive = false,
        diacriticSensitive = false,
        wholeWord = false
    )

    fun toggleSearch(visible: Boolean) {
        if (!visible) newSearchRequest()
        uiState.update {
            if (!visible) {
                it.copy(
                    isSearchVisible = false,
                    isSearching = false,
                    searchQuery = "",
                    searchResults = emptyList(),
                    activeSearchResultIndex = -1,
                    isSearchPanelCollapsed = false,
                    searchSubmittedQuery = null
                )
            } else {
                it.copy(isSearchVisible = true, isSearchPanelCollapsed = false)
            }
        }
    }

    /** Cancels any running search and closes the search UI; used when the publication reopens. */
    fun reset() {
        newSearchRequest()
        uiState.update {
            it.copy(
                isSearchVisible = false,
                isSearching = false,
                searchQuery = "",
                searchResults = emptyList(),
                activeSearchResultIndex = -1,
                isSearchPanelCollapsed = false,
                searchSubmittedQuery = null
            )
        }
    }

    fun expandSearchPanel() {
        uiState.update { it.copy(isSearchPanelCollapsed = false) }
    }

    fun updateSearchQuery(query: String) {
        uiState.update { it.copy(searchQuery = query) }
    }

    fun setMatchTypedTashkeel(enabled: Boolean) {
        val state = uiState.value
        if (state.matchTypedTashkeel == enabled) return
        uiState.update { it.copy(matchTypedTashkeel = enabled) }
        // Keep parity with the built-in reader: a submitted query re-runs immediately so the
        // result count reflects the new mark mode; an unsubmitted query waits for Search.
        val submittedQuery = state.searchSubmittedQuery
        if (submittedQuery != null && submittedQuery == state.searchQuery.trim()) {
            executeSearch()
        }
    }

    fun executeSearch() {
        val publication = publicationProvider() ?: return
        val state = uiState.value
        val query = state.searchQuery.trim()
        val requestId = newSearchRequest()
        if (query.isEmpty()) {
            uiState.update {
                it.copy(
                    searchResults = emptyList(),
                    isSearching = false,
                    activeSearchResultIndex = -1,
                    searchSubmittedQuery = null
                )
            }
            return
        }
        val options = SearchService.Options(
            caseSensitive = false,
            diacriticSensitive = state.matchTypedTashkeel,
            wholeWord = false
        )
        searchJob = scope.launch {
            if (requestId != searchRequestId) return@launch
            uiState.update { it.copy(isSearching = true, isSearchPanelCollapsed = false) }
            val matches = try {
                withContext(Dispatchers.IO) {
                    searchPublication(publication, query, options)
                }
            } catch (err: CancellationException) {
                throw err
            } catch (err: Throwable) {
                emptyList()
            }
            if (requestId != searchRequestId) return@launch
            val firstIdx = if (matches.isNotEmpty()) 0 else -1
            uiState.update {
                it.copy(
                    isSearching = false,
                    searchResults = matches,
                    activeSearchResultIndex = firstIdx,
                    searchSubmittedQuery = query
                )
            }
        }
    }

    private suspend fun searchPublication(
        publication: Publication,
        query: String,
        options: SearchService.Options
    ): List<Locator> {
        val iterator = publication.search(query, options) ?: return emptyList()
        try {
            val mapper = ReadiumLocatorMapper(publication, fileHash)
            val results = mutableListOf<Locator>()
            while (results.size < maxResults) {
                when (val next = iterator.next()) {
                    is Try.Success -> {
                        val collection = next.value ?: break
                        for (locator in collection.locators) {
                            if (results.size >= maxResults) break
                            results.add(mapper.toBookEra(locator))
                        }
                    }
                    is Try.Failure -> break
                }
            }
            return results
        } finally {
            runCatching { iterator.close() }
        }
    }

    fun jumpToSearchMatchAt(index: Int) {
        val results = uiState.value.searchResults
        if (results.isEmpty() || index !in results.indices) return
        val locator = results[index]
        uiState.update {
            it.copy(
                activeSearchResultIndex = index,
                searchJumpCount = it.searchJumpCount + 1,
                isSearchPanelCollapsed = true
            )
        }
        navigate(locator)
    }

    fun nextSearchMatch() {
        val state = uiState.value
        if (state.searchResults.isEmpty()) return
        val nextIdx = if (state.activeSearchResultIndex < 0) {
            0
        } else {
            (state.activeSearchResultIndex + 1) % state.searchResults.size
        }
        jumpToSearchMatchAt(nextIdx)
    }

    fun previousSearchMatch() {
        val state = uiState.value
        if (state.searchResults.isEmpty()) return
        val previousIdx = if (state.activeSearchResultIndex <= 0) {
            state.searchResults.lastIndex
        } else {
            state.activeSearchResultIndex - 1
        }
        jumpToSearchMatchAt(previousIdx)
    }

    /** Opens search with the selected passage and runs it immediately. */
    fun searchSelectionInBook(text: String) {
        val query = text.trim()
        if (query.isEmpty()) return
        uiState.update {
            it.copy(
                isSelectionActive = false,
                selectedText = "",
                showNoteDialogForSelection = false,
                isSearchVisible = true,
                isSearchPanelCollapsed = false,
                searchQuery = query
            )
        }
        executeSearch()
    }

    /**
     * Returns true when the annotation's quote is found in its resource, false when Readium
     * definitely no longer finds it, and null when the check could not run. Only a definite
     * false marks an annotation orphaned; a search error leaves the stored flag untouched.
     */
    suspend fun isQuotePresent(publication: Publication, annotation: BookAnnotation): Boolean? {
        val probe = ReadiumAnnotationMapper.quoteProbe(annotation.quotedText) ?: return null
        return try {
            withContext(Dispatchers.IO) {
                val iterator = publication.search(probe, searchOptions())
                    ?: return@withContext null
                try {
                    var found = false
                    var failed = false
                    while (true) {
                        when (val next = iterator.next()) {
                            is Try.Success -> {
                                val collection = next.value ?: break
                                if (collection.locators.isNotEmpty()) {
                                    val mapped = collection.locators.map { locator ->
                                        ReadiumLocatorMapper.toBookEraLocator(locator, annotation.fileHash)
                                    }
                                    if (ReadiumAnnotationMapper.searchConfirmsQuote(annotation, mapped)) {
                                        found = true
                                        break
                                    }
                                }
                            }
                            is Try.Failure -> {
                                failed = true
                                break
                            }
                        }
                    }
                    when {
                        found -> true
                        failed -> null
                        else -> false
                    }
                } finally {
                    runCatching { iterator.close() }
                }
            }
        } catch (err: CancellationException) {
            throw err
        } catch (err: Throwable) {
            null
        }
    }
}
