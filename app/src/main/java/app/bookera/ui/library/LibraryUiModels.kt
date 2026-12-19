package app.bookera.ui.library

import app.bookera.core.contracts.BookFormat
import app.bookera.data.scan.ScanProgressState
import app.bookera.domain.model.AnnotationColorKey
import app.bookera.domain.model.AnnotationKind
import app.bookera.domain.model.BookCollection
import app.bookera.domain.model.FolderCount
import app.bookera.domain.model.FormatCount
import app.bookera.domain.model.LibrarySortOption
import app.bookera.domain.model.LibraryViewMode
import app.bookera.domain.model.NameCount
import app.bookera.domain.model.StorageAccessTier

enum class LibrarySection {
    READING_NOW,
    ALL_BOOKS,
    FAVORITES,
    TO_READ,
    HAVE_READ,
    COLLECTIONS,
    AUTHORS,
    SERIES,
    FORMATS,
    FOLDERS,
    QUOTES_AND_NOTES,
    TRASH;

    val isBookListSection: Boolean
        get() = when (this) {
            READING_NOW, ALL_BOOKS, FAVORITES, TO_READ, HAVE_READ, TRASH -> true
            COLLECTIONS, AUTHORS, SERIES, FORMATS, FOLDERS, QUOTES_AND_NOTES -> false
        }

    val isGroupedFacetSection: Boolean
        get() = when (this) {
            COLLECTIONS, AUTHORS, SERIES, FORMATS, FOLDERS -> true
            else -> false
        }
}

sealed interface LibraryDrillDown {
    data object None : LibraryDrillDown
    data class CollectionBooks(val collectionId: Long, val name: String) : LibraryDrillDown
    data class AuthorBooks(val author: String) : LibraryDrillDown
    data class SeriesBooks(val series: String) : LibraryDrillDown
    data class FormatBooks(val format: BookFormat) : LibraryDrillDown
    data class FolderBooks(val folderPath: String) : LibraryDrillDown
}

sealed interface LibraryContentState {
    data object Loading : LibraryContentState
    data object Populated : LibraryContentState
}

data class LibraryUiState(
    val contentState: LibraryContentState = LibraryContentState.Loading,
    val activeSection: LibrarySection = LibrarySection.ALL_BOOKS,
    val drillDown: LibraryDrillDown = LibraryDrillDown.None,
    val viewMode: LibraryViewMode = LibraryViewMode.LIST,
    val sortOption: LibrarySortOption = LibrarySortOption.LAST_OPENED,
    val sortAscending: Boolean = false,
    val searchQuery: String = "",
    val isSearchActive: Boolean = false,
    val onlyDuplicates: Boolean = false,
    val storageAccessTier: StorageAccessTier = StorageAccessTier.UNSET,
    val scanState: ScanProgressState = ScanProgressState(),
    val isUserRefreshing: Boolean = false,
    val totalBookCount: Int = 0,
    val duplicateHashes: Set<String> = emptySet(),
    val watchedFolderCount: Int = 0,
    val collections: List<BookCollection> = emptyList(),
    val authors: List<NameCount> = emptyList(),
    val seriesList: List<NameCount> = emptyList(),
    val formats: List<FormatCount> = emptyList(),
    val folders: List<FolderCount> = emptyList(),
    val annotationKindFilter: AnnotationKind? = null,
    val annotationColorFilter: AnnotationColorKey? = null
) {
    val isShowingBookList: Boolean
        get() = activeSection.isBookListSection || drillDown != LibraryDrillDown.None
}
