package app.bookera.data.local.dao

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import app.bookera.core.contracts.BookFormat
import app.bookera.data.local.entity.BookEntity
import app.bookera.domain.model.ReadingStatus
import kotlinx.coroutines.flow.Flow

data class BookWithProgress(
    @Embedded val book: BookEntity,
    val totalProgression: Double?
)

data class NameCountRow(
    val name: String,
    val count: Int
)

data class FormatCountRow(
    val format: BookFormat,
    val count: Int
)

data class FolderCountRow(
    val folderPath: String,
    val count: Int
)

data class DuplicateCountRow(
    val fileHash: String,
    val count: Int,
    val sampleTitle: String
)

@Dao
interface BookDao {
    @Query(
        """
        SELECT b.*, rp.totalProgression AS totalProgression
        FROM books b
        LEFT JOIN reading_progress rp ON b.fileHash = rp.fileHash
        WHERE b.isInTrash = :inTrash
          AND (:status IS NULL OR b.readingStatus = :status)
          AND (:onlyFavorites = 0 OR b.isFavorite = 1)
          AND (:format IS NULL OR b.format = :format)
          AND (:author IS NULL OR b.author = :author)
          AND (:series IS NULL OR b.series = :series)
          AND (:folderPath IS NULL OR b.folderPath = :folderPath)
          AND (
              :collectionId IS NULL OR EXISTS (
                  SELECT 1 FROM book_collection_cross_ref bc
                  WHERE bc.fileHash = b.fileHash AND bc.collectionId = :collectionId
              )
          )
          AND (
              :onlyDuplicates = 0 OR EXISTS (
                  SELECT 1 FROM books b2
                  WHERE b2.fileHash = b.fileHash
                    AND b2.isInTrash = :inTrash
                    AND b2.id != b.id
              )
          )
          AND (
              :searchQuery = ''
              OR b.title LIKE '%' || :searchQuery || '%'
              OR COALESCE(b.author, '') LIKE '%' || :searchQuery || '%'
              OR COALESCE(b.series, '') LIKE '%' || :searchQuery || '%'
              OR b.displayName LIKE '%' || :searchQuery || '%'
          )
        ORDER BY
          CASE WHEN :sortBy = 'LAST_OPENED' AND :ascending = 0 THEN COALESCE(b.lastOpenedAt, b.addedAt) END DESC,
          CASE WHEN :sortBy = 'LAST_OPENED' AND :ascending = 1 THEN COALESCE(b.lastOpenedAt, b.addedAt) END ASC,
          CASE WHEN :sortBy = 'TITLE' AND :ascending = 0 THEN b.title COLLATE NOCASE END DESC,
          CASE WHEN :sortBy = 'TITLE' AND :ascending = 1 THEN b.title COLLATE NOCASE END ASC,
          CASE WHEN :sortBy = 'AUTHOR' AND :ascending = 0 THEN COALESCE(b.author, '') COLLATE NOCASE END DESC,
          CASE WHEN :sortBy = 'AUTHOR' AND :ascending = 1 THEN COALESCE(b.author, '') COLLATE NOCASE END ASC,
          CASE WHEN :sortBy = 'SIZE' AND :ascending = 0 THEN b.fileSizeBytes END DESC,
          CASE WHEN :sortBy = 'SIZE' AND :ascending = 1 THEN b.fileSizeBytes END ASC,
          CASE WHEN :sortBy = 'PROGRESS' AND :ascending = 0 THEN COALESCE(rp.totalProgression, 0.0) END DESC,
          CASE WHEN :sortBy = 'PROGRESS' AND :ascending = 1 THEN COALESCE(rp.totalProgression, 0.0) END ASC,
          CASE WHEN :sortBy = 'ADDED' AND :ascending = 0 THEN b.addedAt END DESC,
          CASE WHEN :sortBy = 'ADDED' AND :ascending = 1 THEN b.addedAt END ASC,
          b.id ASC
        """
    )
    fun pagingLibrary(
        status: ReadingStatus?,
        onlyFavorites: Boolean,
        format: BookFormat?,
        folderPath: String?,
        collectionId: Long?,
        inTrash: Boolean,
        searchQuery: String,
        sortBy: String,
        ascending: Boolean,
        author: String? = null,
        series: String? = null,
        onlyDuplicates: Boolean = false
    ): PagingSource<Int, BookWithProgress>

    @Query("SELECT COUNT(*) FROM books WHERE isInTrash = 0")
    fun observeCount(): Flow<Int>

    @Query("SELECT * FROM books ORDER BY id ASC")
    fun observeAllBooks(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books ORDER BY id ASC")
    suspend fun getAllBooks(): List<BookEntity>

    @Query("SELECT * FROM books WHERE id = :id")
    suspend fun getById(id: Long): BookEntity?

    @Query("SELECT * FROM books WHERE uri = :uri LIMIT 1")
    suspend fun getByUri(uri: String): BookEntity?

    @Query("SELECT * FROM books WHERE fileHash = :fileHash")
    suspend fun getByFileHash(fileHash: String): List<BookEntity>

    @Query("SELECT * FROM books WHERE fileHash = :fileHash ORDER BY id ASC")
    fun observeByFileHash(fileHash: String): Flow<List<BookEntity>>

    @Query(
        """
        SELECT author AS name, COUNT(*) AS count
        FROM books
        WHERE isInTrash = 0 AND author IS NOT NULL AND TRIM(author) != ''
        GROUP BY author
        ORDER BY author COLLATE NOCASE ASC
        """
    )
    fun observeAuthorsWithCounts(): Flow<List<NameCountRow>>

    @Query(
        """
        SELECT series AS name, COUNT(*) AS count
        FROM books
        WHERE isInTrash = 0 AND series IS NOT NULL AND TRIM(series) != ''
        GROUP BY series
        ORDER BY series COLLATE NOCASE ASC
        """
    )
    fun observeSeriesWithCounts(): Flow<List<NameCountRow>>

    @Query(
        """
        SELECT format AS format, COUNT(*) AS count
        FROM books
        WHERE isInTrash = 0
        GROUP BY format
        ORDER BY count DESC
        """
    )
    fun observeFormatsWithCounts(): Flow<List<FormatCountRow>>

    @Query(
        """
        SELECT folderPath AS folderPath, COUNT(*) AS count
        FROM books
        WHERE isInTrash = 0 AND folderPath IS NOT NULL AND TRIM(folderPath) != ''
        GROUP BY folderPath
        ORDER BY folderPath COLLATE NOCASE ASC
        """
    )
    fun observeFoldersWithCounts(): Flow<List<FolderCountRow>>

    @Query(
        """
        SELECT fileHash AS fileHash, COUNT(*) AS count, MIN(title) AS sampleTitle
        FROM books
        WHERE isInTrash = 0
        GROUP BY fileHash
        HAVING COUNT(*) > 1
        ORDER BY count DESC, sampleTitle COLLATE NOCASE ASC
        """
    )
    fun observeDuplicates(): Flow<List<DuplicateCountRow>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(book: BookEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(books: List<BookEntity>): List<Long>

    @Update
    suspend fun update(book: BookEntity)

    @Update
    suspend fun updateAll(books: List<BookEntity>)

    @Transaction
    suspend fun applyReconciliation(
        toInsert: List<BookEntity>,
        toUpdate: List<BookEntity>
    ) {
        if (toUpdate.isNotEmpty()) {
            updateAll(toUpdate)
        }
        if (toInsert.isNotEmpty()) {
            insertAll(toInsert)
        }
    }

    @Query("UPDATE books SET readingStatus = :status, updatedAt = :updatedAt WHERE id = :bookId")
    suspend fun updateReadingStatus(
        bookId: Long,
        status: ReadingStatus,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("UPDATE books SET isFavorite = :isFavorite, updatedAt = :updatedAt WHERE id = :bookId")
    suspend fun setFavorite(
        bookId: Long,
        isFavorite: Boolean,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("UPDATE books SET isInTrash = :inTrash, updatedAt = :updatedAt WHERE id = :bookId")
    suspend fun setInTrash(
        bookId: Long,
        inTrash: Boolean,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("UPDATE books SET isAvailable = :isAvailable, updatedAt = :updatedAt WHERE id = :bookId")
    suspend fun setAvailableById(
        bookId: Long,
        isAvailable: Boolean,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("UPDATE books SET isAvailable = :isAvailable, updatedAt = :updatedAt WHERE fileHash = :fileHash")
    suspend fun setAvailableByFileHash(
        fileHash: String,
        isAvailable: Boolean,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("UPDATE books SET lastOpenedAt = :lastOpenedAt WHERE id = :bookId")
    suspend fun updateLastOpenedAt(bookId: Long, lastOpenedAt: Long)

    @Query(
        """
        UPDATE books
        SET title = :title,
            author = :author,
            series = :series,
            seriesIndex = :seriesIndex,
            language = :language,
            coverPath = :coverPath
        WHERE id = :bookId
        """
    )
    suspend fun updateExtractedMetadata(
        bookId: Long,
        title: String,
        author: String?,
        series: String?,
        seriesIndex: Float?,
        language: String?,
        coverPath: String?
    )

    @Query("DELETE FROM books WHERE id = :bookId")
    suspend fun deleteById(bookId: Long)

    @Query("DELETE FROM books WHERE fileHash = :fileHash")
    suspend fun deleteByFileHash(fileHash: String)
}
