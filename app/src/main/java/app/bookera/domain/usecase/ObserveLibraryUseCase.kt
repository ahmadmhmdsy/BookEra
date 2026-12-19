package app.bookera.domain.usecase

import androidx.paging.PagingData
import app.bookera.data.repository.LibraryRepository
import app.bookera.domain.model.BookCollection
import app.bookera.domain.model.FolderCount
import app.bookera.domain.model.FormatCount
import app.bookera.domain.model.LibraryBook
import app.bookera.domain.model.LibraryFilter
import app.bookera.domain.model.LibrarySortConfig
import app.bookera.domain.model.NameCount
import app.bookera.domain.model.WatchedFolder
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class ObserveLibraryUseCase(
    private val libraryRepository: LibraryRepository
) {
    fun pagedBooks(
        filter: LibraryFilter = LibraryFilter(),
        sort: LibrarySortConfig = LibrarySortConfig()
    ): Flow<PagingData<LibraryBook>> = libraryRepository.observePagedBooks(filter, sort)

    fun bookCount(): Flow<Int> = libraryRepository.observeBookCount()

    fun duplicateHashes(): Flow<Set<String>> =
        libraryRepository.observeDuplicates().map { groups ->
            groups.map { it.fileHash }.toSet()
        }

    fun watchedFolders(): Flow<List<WatchedFolder>> =
        libraryRepository.observeWatchedFolders()

    fun collections(): Flow<List<BookCollection>> =
        libraryRepository.observeCollections()

    fun collectionIdsForBook(fileHash: String): Flow<List<Long>> =
        libraryRepository.observeCollectionIdsForBook(fileHash)

    fun authorsWithCounts(): Flow<List<NameCount>> =
        libraryRepository.observeAuthorsWithCounts()

    fun seriesWithCounts(): Flow<List<NameCount>> =
        libraryRepository.observeSeriesWithCounts()

    fun formatsWithCounts(): Flow<List<FormatCount>> =
        libraryRepository.observeFormatsWithCounts()

    fun foldersWithCounts(): Flow<List<FolderCount>> =
        libraryRepository.observeFoldersWithCounts()
}
