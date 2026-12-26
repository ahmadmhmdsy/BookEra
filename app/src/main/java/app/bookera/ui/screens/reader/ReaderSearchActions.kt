package app.bookera.ui.screens.reader

import app.bookera.core.contracts.LayoutKind
import app.bookera.core.contracts.Locator
import app.bookera.core.contracts.OpenedDocument
import app.bookera.domain.reader.PagedPageRenderer
import app.bookera.domain.reader.SearchOptionsAware
import app.bookera.domain.reader.TextSearchOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Search inside the open book and moving between its matches. */
internal class ReaderSearchActions(
    private val session: ReaderSession,
    private val anchors: ReaderAnchors,
    private val navigator: ReaderNavigator,
    private val pages: ReaderPagedCache
) {

    private var searchRequestId = 0

    /** Stopped as soon as its answer is not wanted: a long PDF is read page by page. */
    private var searchJob: Job? = null

    private fun newSearchRequest(): Int {
        searchJob?.cancel()
        return ++searchRequestId
    }

    fun toggleSearch(visible: Boolean) {
        if (!visible) newSearchRequest()
        session.uiState.update {
            if (!visible) {
                it.copy(
                    isSearchVisible = false,
                    isSearching = false,
                    searchQuery = "",
                    searchResults = emptyList(),
                    activeSearchResultIndex = -1,
                    currentUnitSearchMatches = emptyList(),
                    searchSubmittedQuery = null
                )
            } else {
                it.copy(isSearchVisible = true, isSearchPanelCollapsed = false)
            }
        }
    }

    fun expandSearchPanel() {
        session.uiState.update { it.copy(isSearchPanelCollapsed = false) }
    }

    fun updateSearchQuery(query: String) {
        session.uiState.update { it.copy(searchQuery = query) }
    }

    fun setMatchTypedTashkeel(enabled: Boolean) {
        val state = session.uiState.value
        if (state.matchTypedTashkeel == enabled) return
        session.uiState.update { it.copy(matchTypedTashkeel = enabled) }
        // A submitted query should reflect the new mode immediately; an unsubmitted
        // query waits for the user to press Search.
        val submittedQuery = state.searchSubmittedQuery
        if (submittedQuery != null && submittedQuery == state.searchQuery.trim()) {
            executeSearch()
        }
    }

    fun executeSearch() {
        val doc = session.openedDocument ?: return
        val state = session.uiState.value
        val query = state.searchQuery.trim()
        val requestId = newSearchRequest()
        if (query.isEmpty()) {
            session.uiState.update {
                it.copy(
                    searchResults = emptyList(),
                    isSearching = false,
                    activeSearchResultIndex = -1,
                    currentUnitSearchMatches = emptyList(),
                    searchSubmittedQuery = null
                )
            }
            return
        }
        val options = TextSearchOptions(matchTypedTashkeel = state.matchTypedTashkeel)
        searchJob = session.scope.launch {
            // The search may have been closed or replaced before this coroutine started.
            if (requestId != searchRequestId) return@launch
            session.uiState.update { it.copy(isSearching = true, isSearchPanelCollapsed = false) }
            val matches = runCatching {
                withContext(Dispatchers.Default) {
                    val searchable = doc as? SearchOptionsAware
                    if (searchable != null) {
                        searchable.search(query, options)
                    } else {
                        doc.search(query)
                    }
                }
            }.getOrDefault(emptyList())
            if (requestId != searchRequestId) return@launch
            val firstIdx = if (matches.isNotEmpty()) 0 else -1
            session.uiState.update { state ->
                val ready = state.contentState as? ReaderContentState.Ready
                state.copy(
                    isSearching = false,
                    searchResults = matches,
                    activeSearchResultIndex = firstIdx,
                    searchSubmittedQuery = query,
                    currentUnitSearchMatches = anchors.computeSearchMatchesForUnit(ready, matches, firstIdx)
                )
            }
        }
    }

    fun jumpToSearchResult(locator: Locator) {
        val idx = session.uiState.value.searchResults.indexOf(locator)
        if (idx >= 0) {
            jumpToSearchMatchAt(idx)
        } else {
            val doc = session.openedDocument ?: return
            val unitIdx = session.resolveUnitIndex(doc, locator)
            if (doc.layoutKind == LayoutKind.PAGED) {
                jumpToPagedMatch(doc, unitIdx, locator)
            } else {
                navigator.jumpToUnitAndOffset(
                    doc = doc,
                    unitIndex = unitIdx,
                    targetCharOffset = locator.charOffset ?: 0,
                    scheduleSave = true
                )
            }
        }
    }

    fun jumpToSearchMatchAt(index: Int) {
        val doc = session.openedDocument ?: return
        val results = session.uiState.value.searchResults
        if (results.isEmpty() || index !in results.indices) return
        val locator = results[index]
        val unitIdx = session.resolveUnitIndex(doc, locator)
        val targetOffset = locator.charOffset ?: 0
        session.uiState.update { state ->
            val ready = state.contentState as? ReaderContentState.Ready
            state.copy(
                activeSearchResultIndex = index,
                searchJumpCount = state.searchJumpCount + 1,
                isSearchPanelCollapsed = true,
                currentUnitSearchMatches = anchors.computeSearchMatchesForUnit(
                    ready = ready,
                    results = results,
                    activeIndex = index
                )
            )
        }
        if (doc.layoutKind == LayoutKind.PAGED) {
            jumpToPagedMatch(doc, unitIdx, locator)
        } else {
            navigator.jumpToUnitAndOffset(
                doc = doc,
                unitIndex = unitIdx,
                targetCharOffset = targetOffset,
                scheduleSave = true
            )
        }
    }

    /**
     * A match on a split page belongs to the half that shows it. The page text tells which half that
     * is; a page with no text (or a match with no place on it) opens on the first half.
     */
    private fun jumpToPagedMatch(doc: OpenedDocument, unitIdx: Int, locator: Locator) {
        session.scope.launch {
            val renderer = doc as? PagedPageRenderer
            if (session.pageView.splitSpreads && renderer != null) {
                // A match on a spread needs the page's shape before its half can be told.
                pages.ensureAspectRatio(renderer, unitIdx)
                if (session.openedDocument !== doc) return@launch
            }
            val ready = session.uiState.value.contentState as? ReaderContentState.Ready
            val slots = session.pageSlotsFor(doc.units)
            var half = 0
            if (slots.isSplit(unitIdx)) {
                val text = pages.pagedTextLru[unitIdx]
                    ?: runCatching { pages.loadPageText(unitIdx) }.getOrNull()
                val rect = text?.rectsFor(locator)?.firstOrNull()
                if (rect != null) {
                    half = slots.halfShowing(unitIdx, rect, ready?.isRtlPageTurn ?: false)
                }
            }
            if (session.openedDocument !== doc) return@launch
            navigator.jumpToUnitAndOffset(
                doc = doc,
                unitIndex = unitIdx,
                targetCharOffset = locator.charOffset ?: 0,
                scheduleSave = true,
                targetHalf = half
            )
        }
    }

    fun nextSearchMatch() {
        val results = session.uiState.value.searchResults
        if (results.isEmpty()) return
        val nextIdx = if (session.uiState.value.activeSearchResultIndex < 0) {
            0
        } else {
            (session.uiState.value.activeSearchResultIndex + 1) % results.size
        }
        jumpToSearchMatchAt(nextIdx)
    }

    fun previousSearchMatch() {
        val results = session.uiState.value.searchResults
        if (results.isEmpty()) return
        val current = session.uiState.value.activeSearchResultIndex
        val prevIdx = if (current <= 0) results.lastIndex else current - 1
        jumpToSearchMatchAt(prevIdx)
    }

    fun searchSelectionInBook() {
        val text = session.uiState.value.selectedText.trim()
        if (text.isEmpty()) return
        session.uiState.update {
            it.copy(
                activeSelection = null,
                selectedText = "",
                showNoteDialogForSelection = false,
                isSearchVisible = true,
                searchQuery = text
            )
        }
        executeSearch()
    }
}
