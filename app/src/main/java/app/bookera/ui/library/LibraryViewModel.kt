package app.bookera.ui.library

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.filter
import app.bookera.core.contracts.BookFormat
import app.bookera.data.repository.AnnotationRepository
import app.bookera.data.repository.LibraryRepository
import app.bookera.data.repository.SettingsRepository
import app.bookera.data.scan.LibraryScanCoordinator
import app.bookera.data.scan.ScanProgressState
import app.bookera.domain.model.AnnotationColorKey
import app.bookera.domain.model.AnnotationFilter
import app.bookera.domain.model.AnnotationKind
import app.bookera.domain.model.AppSettings
import app.bookera.domain.model.BookAnnotation
import app.bookera.domain.model.BookCollection
import app.bookera.domain.model.FolderCount
import app.bookera.domain.model.FormatCount
import app.bookera.domain.model.LibraryBook
import app.bookera.domain.model.LibraryFilter
import app.bookera.domain.model.LibrarySortConfig
import app.bookera.domain.model.LibrarySortOption
import app.bookera.domain.model.LibraryViewMode
import app.bookera.domain.model.NameCount
import app.bookera.domain.model.ReadingStatus
import app.bookera.domain.model.StorageAccessTier
import app.bookera.domain.model.WatchedFolder
import app.bookera.domain.usecase.ObserveLibraryUseCase
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModel(
    private val observeLibraryUseCase: ObserveLibraryUseCase,
    private val libraryRepository: LibraryRepository,
    private val annotationRepository: AnnotationRepository,
    private val settingsRepository: SettingsRepository,
    private val scanCoordinator: LibraryScanCoordinator
) : ViewModel() {

    private val activeSection = MutableStateFlow(LibrarySection.ALL_BOOKS)
    private val drillDown = MutableStateFlow<LibraryDrillDown>(LibraryDrillDown.None)
    private val searchQuery = MutableStateFlow("")
    private val isSearchActive = MutableStateFlow(false)
    private val onlyDuplicates = MutableStateFlow(false)
    private val userRefreshRequested = MutableStateFlow(false)
    private val annotationKindFilter = MutableStateFlow<AnnotationKind?>(null)
    private val annotationColorFilter = MutableStateFlow<AnnotationColorKey?>(null)

    private data class QueryParams(
        val filter: LibraryFilter,
        val sort: LibrarySortConfig
    )

    private val bookQueryParams: Flow<QueryParams> = combine(
        activeSection,
        drillDown,
        searchQuery,
        onlyDuplicates,
        settingsRepository.settings.map { it.librarySortOption to it.librarySortAscending }.distinctUntilChanged()
    ) { section, currentDrillDown, query, duplicatesOnly, (sortOption, sortAscending) ->
        val filter = buildFilter(
            section = section,
            drillDown = currentDrillDown,
            searchQuery = query,
            onlyDuplicates = duplicatesOnly
        )
        QueryParams(
            filter = filter,
            sort = LibrarySortConfig(option = sortOption, ascending = sortAscending)
        )
    }.distinctUntilChanged()

    val pagedBooks: Flow<PagingData<LibraryBook>> = bookQueryParams
        .flatMapLatest { params ->
            observeLibraryUseCase.pagedBooks(filter = params.filter, sort = params.sort)
        }
        .cachedIn(viewModelScope)

    val pagedAnnotations: Flow<PagingData<BookAnnotation>> = combine(
        annotationKindFilter,
        annotationColorFilter,
        searchQuery
    ) { kind, color, query ->
        Triple(kind, color, query.trim())
    }.distinctUntilChanged()
        .flatMapLatest { (kind, color, trimmedQuery) ->
            annotationRepository.observePagedAnnotations(
                AnnotationFilter(colorKey = color, kind = kind)
            ).map { pagingData ->
                if (trimmedQuery.isEmpty()) {
                    pagingData
                } else {
                    pagingData.filter { ann ->
                        ann.bookTitleSnapshot.contains(trimmedQuery, ignoreCase = true) ||
                            ann.quotedText.orEmpty().contains(trimmedQuery, ignoreCase = true) ||
                            ann.noteText.orEmpty().contains(trimmedQuery, ignoreCase = true)
                    }
                }
            }
        }
        .cachedIn(viewModelScope)

    private val facetsFlow = combine(
        observeLibraryUseCase.collections(),
        observeLibraryUseCase.authorsWithCounts(),
        observeLibraryUseCase.seriesWithCounts(),
        observeLibraryUseCase.formatsWithCounts(),
        observeLibraryUseCase.foldersWithCounts()
    ) { collections, authors, series, formats, folders ->
        FacetSnapshot(collections, authors, series, formats, folders)
    }

    private val sectionStateFlow = combine(
        activeSection,
        drillDown,
        searchQuery,
        isSearchActive,
        onlyDuplicates
    ) { section, currentDrill, query, searchOpen, dupOnly ->
        SectionSnapshot(section, currentDrill, query, searchOpen, dupOnly)
    }

    private val annotationFilterFlow = combine(
        annotationKindFilter,
        annotationColorFilter
    ) { kind, color ->
        kind to color
    }

    val uiState: StateFlow<LibraryUiState> = combine(
        sectionStateFlow,
        observeLibraryUseCase.bookCount(),
        settingsRepository.settings,
        scanCoordinator.scanState,
        userRefreshRequested,
        observeLibraryUseCase.duplicateHashes(),
        observeLibraryUseCase.watchedFolders(),
        facetsFlow,
        annotationFilterFlow
    ) { values ->
        val sectionSnap = values[0] as SectionSnapshot
        val bookCount = values[1] as Int
        val appSettings = values[2] as AppSettings
        val scanState = values[3] as ScanProgressState
        val isRefreshing = values[4] as Boolean
        @Suppress("UNCHECKED_CAST")
        val duplicateHashes = values[5] as Set<String>
        @Suppress("UNCHECKED_CAST")
        val watchedFolders = values[6] as List<WatchedFolder>
        val facets = values[7] as FacetSnapshot
        @Suppress("UNCHECKED_CAST")
        val annFilter = values[8] as Pair<AnnotationKind?, AnnotationColorKey?>

        val currentDrill = sectionSnap.drillDown
        val syncedDrill = if (currentDrill is LibraryDrillDown.CollectionBooks) {
            val freshCollection = facets.collections.firstOrNull { it.id == currentDrill.collectionId }
            if (freshCollection != null) {
                currentDrill.copy(name = freshCollection.name)
            } else {
                LibraryDrillDown.None
            }
        } else {
            currentDrill
        }

        LibraryUiState(
            contentState = LibraryContentState.Populated,
            activeSection = sectionSnap.activeSection,
            drillDown = syncedDrill,
            viewMode = appSettings.libraryViewMode,
            sortOption = appSettings.librarySortOption,
            sortAscending = appSettings.librarySortAscending,
            searchQuery = sectionSnap.searchQuery,
            isSearchActive = sectionSnap.isSearchActive,
            onlyDuplicates = sectionSnap.onlyDuplicates,
            storageAccessTier = appSettings.storageAccessTier,
            scanState = scanState,
            isUserRefreshing = isRefreshing && scanState.isScanning,
            totalBookCount = bookCount,
            duplicateHashes = duplicateHashes,
            watchedFolderCount = watchedFolders.size,
            collections = facets.collections,
            authors = facets.authors,
            seriesList = facets.series,
            formats = facets.formats,
            folders = facets.folders,
            annotationKindFilter = annFilter.first,
            annotationColorFilter = annFilter.second
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = LibraryUiState()
    )

    fun selectSection(section: LibrarySection) {
        activeSection.value = section
        drillDown.value = LibraryDrillDown.None
        if (!section.isBookListSection) {
            onlyDuplicates.value = false
        }
    }

    fun openCollection(collection: BookCollection) {
        activeSection.value = LibrarySection.COLLECTIONS
        drillDown.value = LibraryDrillDown.CollectionBooks(collection.id, collection.name)
    }

    fun openAuthor(author: String) {
        activeSection.value = LibrarySection.AUTHORS
        drillDown.value = LibraryDrillDown.AuthorBooks(author)
    }

    fun openSeries(series: String) {
        activeSection.value = LibrarySection.SERIES
        drillDown.value = LibraryDrillDown.SeriesBooks(series)
    }

    fun openFormat(format: BookFormat) {
        activeSection.value = LibrarySection.FORMATS
        drillDown.value = LibraryDrillDown.FormatBooks(format)
    }

    fun openFolder(folderPath: String) {
        activeSection.value = LibrarySection.FOLDERS
        drillDown.value = LibraryDrillDown.FolderBooks(folderPath)
    }

    fun navigateBackFromDrillDown() {
        drillDown.value = LibraryDrillDown.None
        onlyDuplicates.value = false
    }

    fun setSearchActive(active: Boolean) {
        isSearchActive.value = active
        if (!active) {
            searchQuery.value = ""
        }
    }

    fun setSearchQuery(query: String) {
        searchQuery.value = query
    }

    fun toggleDuplicatesFilter() {
        onlyDuplicates.value = !onlyDuplicates.value
    }

    fun clearActiveListFilters() {
        searchQuery.value = ""
        isSearchActive.value = false
        onlyDuplicates.value = false
    }

    fun toggleViewMode() {
        viewModelScope.launch {
            val current = settingsRepository.settings.first().libraryViewMode
            val next = if (current == LibraryViewMode.LIST) LibraryViewMode.GRID else LibraryViewMode.LIST
            settingsRepository.setLibraryViewMode(next)
        }
    }

    fun selectSortOption(option: LibrarySortOption) {
        viewModelScope.launch {
            val current = settingsRepository.settings.first()
            val ascending = if (current.librarySortOption == option) {
                !current.librarySortAscending
            } else {
                defaultAscendingFor(option)
            }
            settingsRepository.setLibrarySort(option, ascending)
        }
    }

    fun setSortAscending(ascending: Boolean) {
        viewModelScope.launch {
            val currentOption = settingsRepository.settings.first().librarySortOption
            settingsRepository.setLibrarySort(currentOption, ascending)
        }
    }

    fun markReadingStatus(bookId: Long, status: ReadingStatus) {
        viewModelScope.launch {
            libraryRepository.updateReadingStatus(bookId, status)
        }
    }

    fun toggleFavorite(book: LibraryBook) {
        viewModelScope.launch {
            libraryRepository.setFavorite(book.id, !book.isFavorite)
        }
    }

    fun moveToTrash(bookId: Long) {
        viewModelScope.launch {
            libraryRepository.setInTrash(bookId, true)
        }
    }

    fun restoreFromTrash(bookId: Long) {
        viewModelScope.launch {
            libraryRepository.setInTrash(bookId, false)
        }
    }

    fun createCollection(name: String, fileHashToAdd: String? = null) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val collectionId = libraryRepository.createCollection(trimmed)
            if (!fileHashToAdd.isNullOrBlank()) {
                libraryRepository.addBookToCollection(collectionId, fileHashToAdd)
            }
        }
    }

    fun renameCollection(collectionId: Long, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            libraryRepository.renameCollection(collectionId, trimmed)
        }
    }

    fun deleteCollection(collectionId: Long) {
        viewModelScope.launch {
            val currentDrill = drillDown.value
            if (currentDrill is LibraryDrillDown.CollectionBooks && currentDrill.collectionId == collectionId) {
                drillDown.value = LibraryDrillDown.None
            }
            libraryRepository.deleteCollection(collectionId)
        }
    }

    fun observeBookCollectionIds(fileHash: String): Flow<List<Long>> =
        observeLibraryUseCase.collectionIdsForBook(fileHash)

    fun setBookInCollection(collectionId: Long, fileHash: String, inCollection: Boolean) {
        viewModelScope.launch {
            if (inCollection) {
                libraryRepository.addBookToCollection(collectionId, fileHash)
            } else {
                libraryRepository.removeBookFromCollection(collectionId, fileHash)
            }
        }
    }

    fun setAnnotationKindFilter(kind: AnnotationKind?) {
        annotationKindFilter.value = if (annotationKindFilter.value == kind) null else kind
    }

    fun setAnnotationColorFilter(colorKey: AnnotationColorKey?) {
        annotationColorFilter.value = if (annotationColorFilter.value == colorKey) null else colorKey
    }

    fun deleteAnnotation(annotationId: Long) {
        viewModelScope.launch {
            annotationRepository.deleteAnnotation(annotationId)
        }
    }

    suspend fun getFilteredAnnotationsForShare(): List<BookAnnotation> {
        val all = annotationRepository.getFilteredAnnotations(
            AnnotationFilter(
                colorKey = annotationColorFilter.value,
                kind = annotationKindFilter.value
            )
        )
        val trimmedQuery = searchQuery.value.trim()
        if (trimmedQuery.isEmpty()) return all
        return all.filter { ann ->
            ann.bookTitleSnapshot.contains(trimmedQuery, ignoreCase = true) ||
                ann.quotedText.orEmpty().contains(trimmedQuery, ignoreCase = true) ||
                ann.noteText.orEmpty().contains(trimmedQuery, ignoreCase = true)
        }
    }

    fun refreshLibrary() {
        viewModelScope.launch {
            userRefreshRequested.value = true
            try {
                scanCoordinator.triggerManualScanAndAwait(reason = "pull_to_refresh")
            } finally {
                userRefreshRequested.value = false
            }
        }
    }

    fun selectScopedTier() {
        viewModelScope.launch {
            settingsRepository.setStorageAccessTier(StorageAccessTier.SCOPED_SAF)
        }
    }

    fun onSafFolderPicked(treeUri: Uri) {
        viewModelScope.launch {
            scanCoordinator.addSafFolder(treeUri)
        }
    }

    fun onStandaloneFilesPicked(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            scanCoordinator.addStandaloneDocuments(uris)
        }
    }

    private fun buildFilter(
        section: LibrarySection,
        drillDown: LibraryDrillDown,
        searchQuery: String,
        onlyDuplicates: Boolean
    ): LibraryFilter {
        return when (drillDown) {
            is LibraryDrillDown.CollectionBooks -> LibraryFilter(
                collectionId = drillDown.collectionId,
                onlyDuplicates = onlyDuplicates,
                searchQuery = searchQuery
            )
            is LibraryDrillDown.AuthorBooks -> LibraryFilter(
                author = drillDown.author,
                onlyDuplicates = onlyDuplicates,
                searchQuery = searchQuery
            )
            is LibraryDrillDown.SeriesBooks -> LibraryFilter(
                series = drillDown.series,
                onlyDuplicates = onlyDuplicates,
                searchQuery = searchQuery
            )
            is LibraryDrillDown.FormatBooks -> LibraryFilter(
                format = drillDown.format,
                onlyDuplicates = onlyDuplicates,
                searchQuery = searchQuery
            )
            is LibraryDrillDown.FolderBooks -> LibraryFilter(
                folderPath = drillDown.folderPath,
                onlyDuplicates = onlyDuplicates,
                searchQuery = searchQuery
            )
            LibraryDrillDown.None -> when (section) {
                LibrarySection.READING_NOW -> LibraryFilter(
                    status = ReadingStatus.READING_NOW,
                    onlyDuplicates = onlyDuplicates,
                    searchQuery = searchQuery
                )
                LibrarySection.ALL_BOOKS -> LibraryFilter(
                    onlyDuplicates = onlyDuplicates,
                    searchQuery = searchQuery
                )
                LibrarySection.FAVORITES -> LibraryFilter(
                    onlyFavorites = true,
                    onlyDuplicates = onlyDuplicates,
                    searchQuery = searchQuery
                )
                LibrarySection.TO_READ -> LibraryFilter(
                    status = ReadingStatus.TO_READ,
                    onlyDuplicates = onlyDuplicates,
                    searchQuery = searchQuery
                )
                LibrarySection.HAVE_READ -> LibraryFilter(
                    status = ReadingStatus.HAVE_READ,
                    onlyDuplicates = onlyDuplicates,
                    searchQuery = searchQuery
                )
                LibrarySection.TRASH -> LibraryFilter(
                    inTrash = true,
                    onlyDuplicates = onlyDuplicates,
                    searchQuery = searchQuery
                )
                else -> LibraryFilter(searchQuery = searchQuery)
            }
        }
    }

    private fun defaultAscendingFor(option: LibrarySortOption): Boolean = when (option) {
        LibrarySortOption.TITLE, LibrarySortOption.AUTHOR -> true
        LibrarySortOption.LAST_OPENED,
        LibrarySortOption.SIZE,
        LibrarySortOption.PROGRESS,
        LibrarySortOption.ADDED -> false
    }

    private data class FacetSnapshot(
        val collections: List<BookCollection>,
        val authors: List<NameCount>,
        val series: List<NameCount>,
        val formats: List<FormatCount>,
        val folders: List<FolderCount>
    )

    private data class SectionSnapshot(
        val activeSection: LibrarySection,
        val drillDown: LibraryDrillDown,
        val searchQuery: String,
        val isSearchActive: Boolean,
        val onlyDuplicates: Boolean
    )

    class Factory(
        private val observeLibraryUseCase: ObserveLibraryUseCase,
        private val libraryRepository: LibraryRepository,
        private val annotationRepository: AnnotationRepository,
        private val settingsRepository: SettingsRepository,
        private val scanCoordinator: LibraryScanCoordinator
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return LibraryViewModel(
                observeLibraryUseCase = observeLibraryUseCase,
                libraryRepository = libraryRepository,
                annotationRepository = annotationRepository,
                settingsRepository = settingsRepository,
                scanCoordinator = scanCoordinator
            ) as T
        }
    }
}
